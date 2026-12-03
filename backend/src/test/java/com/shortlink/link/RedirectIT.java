package com.shortlink.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.infra.cache.RedisKeys;
import com.shortlink.infra.mq.MqNames;
import com.shortlink.link.service.RedirectCacheService;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.core.AnonymousQueue;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T09 验收：302 / 410 / 404 / 429、缓存命中与负缓存、批量失效、点击事件投递。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RedirectIT {

    private static final String EMAIL = "t09-redirect@short.example.com";
    private static final String PASSWORD = "Str0ngPass1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private RedirectCacheService redirectCacheService;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private RabbitAdmin rabbitAdmin;

    @Autowired
    private MqNames mqNames;

    private String access;
    private Long userId;

    @BeforeEach
    @AfterEach
    void clean() {
        jdbcTemplate.update("DELETE FROM link_click_daily WHERE link_id IN "
                + "(SELECT id FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't09-%'))");
        jdbcTemplate.update("DELETE FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't09-%')");
        jdbcTemplate.update("DELETE FROM user_sessions WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't09-%')");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 't09-%'");
    }

    @Test
    void activeLinkReturns302AndPublishesClickEvent() throws Exception {
        register();
        String code = createLink("https://example.com/redirect-target", "1M");

        Queue probe = new Queue("t09.probe." + System.nanoTime(), false, true, true);
        rabbitAdmin.declareQueue(probe);
        rabbitAdmin.declareBinding(BindingBuilder.bind(probe)
                .to(new TopicExchange(mqNames.clickExchange())).with(mqNames.clickRoutingKey()));
        try {
            MvcResult result = redirect(code);
            assertThat(result.getResponse().getStatus()).isEqualTo(302);
            assertThat(result.getResponse().getHeader("Location")).isEqualTo("https://example.com/redirect-target");
            assertThat(result.getResponse().getHeader("Cache-Control")).contains("no-store");

            Message message = rabbitTemplate.receive(probe.getName(), 3000);
            assertThat(message).isNotNull();
            assertThat(new String(message.getBody(), StandardCharsets.UTF_8)).contains(code);
        } finally {
            rabbitAdmin.deleteQueue(probe.getName());
        }
    }

    @Test
    void expiredDeletedPausedAndUnknownMapToCorrectStatus() throws Exception {
        register();
        String pausedCode = createLink("https://example.com/paused", "1M");
        long pausedId = linkId(pausedCode);
        patch("/api/v1/links/" + pausedId, Map.of("enabled", false));
        assertThat(redirect(pausedCode).getResponse().getStatus()).isEqualTo(404);

        String deletedCode = createLink("https://example.com/deleted", "1M");
        long deletedId = linkId(deletedCode);
        mockMvc.perform(delete("/api/v1/links/" + deletedId).header("Authorization", "Bearer " + access));
        assertThat(redirect(deletedCode).getResponse().getStatus()).isEqualTo(410);

        String expiredCode = "t09expired01";
        insertLink(expiredCode, "https://example.com/expired", LocalDateTime.now().minusDays(1), "ACTIVE");
        assertThat(redirect(expiredCode).getResponse().getStatus()).isEqualTo(410);

        assertThat(redirect("t09unknown000").getResponse().getStatus()).isEqualTo(404);
        assertThat(redirect("t09unknown000").getResponse().getStatus()).isEqualTo(404);
        assertThat(redisTemplate.opsForValue().get(RedisKeys.link("t09unknown000"))).isEqualTo("__NULL__");
    }

    @Test
    void cacheHitAvoidsDatabaseAndUserInvalidationRemovesIt() throws Exception {
        register();
        String code = createLink("https://example.com/cache-hit", "1M");
        assertThat(redirect(code).getResponse().getStatus()).isEqualTo(302);

        jdbcTemplate.update("DELETE FROM short_links WHERE code = ?", code);
        assertThat(redirect(code).getResponse().getStatus()).isEqualTo(302);

        redirectCacheService.invalidateByUser(userId);
        assertThat(redirect(code).getResponse().getStatus()).isEqualTo(404);
    }

    @Test
    void permanentLinkRequiresVip() throws Exception {
        register();
        String code = "t09perm" + (System.nanoTime() % 100000);
        redirectCacheService.invalidate(code);
        insertLink(code, "https://example.com/permanent", null, "ACTIVE");

        assertThat(redirect(code).getResponse().getStatus()).isEqualTo(404);
        jdbcTemplate.update("UPDATE users SET vip_expire_at = ? WHERE id = ?",
                LocalDateTime.now().plusDays(1), userId);
        redirectCacheService.invalidate(code);
        assertThat(redirect(code).getResponse().getStatus()).isEqualTo(302);
    }

    private void register() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", EMAIL, "password", PASSWORD))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        access = json(result).path("data").path("accessToken").asText();
        userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, EMAIL);
    }

    private String createLink(String targetUrl, String expiry) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("targetUrl", targetUrl, "expiry", expiry))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return json(result).path("data").path("link").path("code").asText();
    }

    private void patch(String url, Map<String, Object> body) throws Exception {
        MvcResult result = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch(url)
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
    }

    private long linkId(String code) {
        return jdbcTemplate.queryForObject("SELECT id FROM short_links WHERE code = ?", Long.class, code);
    }

    private void insertLink(String code, String targetUrl, LocalDateTime expiresAt, String status) {
        jdbcTemplate.update("INSERT INTO short_links (user_id, code, target_url, status, expires_at) VALUES (?, ?, ?, ?, ?)",
                userId, code, targetUrl, status, expiresAt);
    }

    private MvcResult redirect(String code) throws Exception {
        return mockMvc.perform(get("/" + code)).andReturn();
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    @Test
    void browserAcceptGetsHtmlErrorPage() throws Exception {
        MvcResult result = mockMvc.perform(get("/notexistshtmlpage")
                        .header("Accept", "text/html"))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(result.getResponse().getContentType()).contains("text/html");
        assertThat(result.getResponse().getContentAsString()).contains("/error?state=notfound");
    }

}
