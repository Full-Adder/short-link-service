package com.shortlink.membership;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.infra.cache.RedisKeys;
import com.shortlink.membership.service.MembershipService;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class MembershipIT {

    private static final String EMAIL = "t11-membership@short.example.com";
    private static final String PASSWORD = "Str0ngPass1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private MembershipService membershipService;

    @Autowired
    private StringRedisTemplate redisTemplate;

    private Long userId;
    private String access;

    @BeforeEach
    void setUp() throws Exception {
        clean();
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", EMAIL, "password", PASSWORD))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        access = json(result).path("data").path("accessToken").asText();
        userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, EMAIL);
    }

    @AfterEach
    void tearDown() {
        clean();
    }

    @Test
    void concurrentExtendsSumWithoutLostUpdate() throws Exception {
        int threads = 2;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        Future<?>[] futures = new Future<?>[threads];
        for (int i = 0; i < threads; i++) {
            futures[i] = executor.submit(() -> {
                start.await();
                membershipService.extend(userId, 10);
                return null;
            });
        }
        start.countDown();
        for (Future<?> future : futures) {
            future.get(10, TimeUnit.SECONDS);
        }
        executor.shutdownNow();

        LocalDateTime expireAt = jdbcTemplate.queryForObject(
                "SELECT vip_expire_at FROM users WHERE id = ?", LocalDateTime.class, userId);
        assertThat(expireAt).isAfter(LocalDateTime.now().plusDays(19).minusMinutes(1));
        assertThat(expireAt).isBefore(LocalDateTime.now().plusDays(21));
    }

    @Test
    void extendingVipInvalidatesUserLinkCache() throws Exception {
        MvcResult create = mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("targetUrl", "https://example.com/vip-cache", "expiry", "1M"))))
                .andReturn();
        String code = json(create).path("data").path("link").path("code").asText();
        redisTemplate.opsForValue().set(RedisKeys.link(code), "cached");

        membershipService.extend(userId, 1);

        assertThat(redisTemplate.hasKey(RedisKeys.link(code))).isFalse();
    }

    @Test
    void expiredMembershipStartsFromNow() {
        jdbcTemplate.update("UPDATE users SET vip_expire_at = ? WHERE id = ?",
                LocalDateTime.now().minusDays(3), userId);

        LocalDateTime newExpire = membershipService.extend(userId, 7);

        assertThat(newExpire).isAfter(LocalDateTime.now().plusDays(6).minusMinutes(1));
        assertThat(newExpire).isBefore(LocalDateTime.now().plusDays(8));
    }

    private void clean() {
        jdbcTemplate.update("DELETE FROM link_click_daily WHERE link_id IN "
                + "(SELECT id FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't11-%'))");
        jdbcTemplate.update("DELETE FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't11-%')");
        jdbcTemplate.update("DELETE FROM user_sessions WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't11-%')");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 't11-%'");
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
