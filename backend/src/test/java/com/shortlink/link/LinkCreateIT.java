package com.shortlink.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.infra.cache.RedisKeys;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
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

/**
 * T06 验收：创建主流程、池位、复用、去重、VIP 能力、错误码、并发。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LinkCreateIT {

    private static final String EMAIL = "t06-create@short.example.com";
    private static final String PASSWORD = "Str0ngPass1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @BeforeEach
    @AfterEach
    void clean() {
        jdbcTemplate.update("DELETE FROM link_click_daily WHERE link_id IN "
                + "(SELECT id FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't06-%'))");
        jdbcTemplate.update("DELETE FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't06-%')");
        jdbcTemplate.update("DELETE FROM user_sessions WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't06-%')");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 't06-%'");
    }

    @Test
    void createsRandomLinkAndWritesCacheIndex() throws Exception {
        String access = register();
        MvcResult result = create(access, "https://example.com/spring-sale", null, "3M");
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode data = json(result).path("data");
        assertThat(data.path("reused").asBoolean()).isFalse();
        assertThat(data.path("deduplicated").asBoolean()).isFalse();
        String code = data.path("link").path("code").asText();
        assertThat(code).hasSize(7).matches("[0-9A-Za-z]{7}");
        assertThat(data.path("link").path("shortUrl").asText()).endsWith("/" + code);
        assertThat(data.path("link").path("status").asText()).isEqualTo("ACTIVE");
        assertThat(data.path("link").path("expiresAt").asText()).isNotBlank();

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT user_id, code, click_count, status FROM short_links WHERE code = ?", code);
        assertThat(row.get("status")).isEqualTo("ACTIVE");
        assertThat(((Number) row.get("click_count")).longValue()).isZero();
        Long userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, EMAIL);
        assertThat(redisTemplate.opsForSet().isMember(RedisKeys.userLinks(userId), code)).isTrue();
    }

    @Test
    void fiveSecondDedupeReturnsOriginalLink() throws Exception {
        String access = register();
        MvcResult first = create(access, "https://example.com/dedupe", null, "1M");
        String code = json(first).path("data").path("link").path("code").asText();

        MvcResult second = create(access, "https://example.com/dedupe", null, "3M");
        assertThat(second.getResponse().getStatus()).isEqualTo(200);
        JsonNode data = json(second).path("data");
        assertThat(data.path("deduplicated").asBoolean()).isTrue();
        assertThat(data.path("link").path("code").asText()).isEqualTo(code);
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM short_links WHERE user_id = (SELECT id FROM users WHERE email = ?)",
                Long.class, EMAIL);
        assertThat(count).isEqualTo(1);
    }

    @Test
    void vipOnlyRulesAndCustomCodeErrors() throws Exception {
        String access = register();

        assertBiz(create(access, "https://example.com/custom", "custom2024", "3M"), 403, 3011);
        assertBiz(create(access, "https://example.com/permanent", null, "PERMANENT"), 403, 3012);

        makeVip();
        MvcResult custom = create(access, "https://example.com/custom", "custom2024", "3M");
        assertThat(custom.getResponse().getStatus()).isEqualTo(201);
        assertBiz(create(access, "https://example.com/custom2", "custom2024", "3M"), 409, 3001);

        assertBiz(create(access, "https://example.com/badfmt", "short", "3M"), 400, 3003);
        assertBiz(create(access, "https://example.com/reserved", "actuator", "3M"), 400, 3002);
        assertBiz(create(access, "ftp://example.com/file", null, "3M"), 400, 4002);
        assertBiz(create(access, "https://example.com/" + "a".repeat(2050), null, "3M"), 400, 4002);

        MvcResult permanent = create(access, "https://example.com/permanent", null, "PERMANENT");
        assertThat(permanent.getResponse().getStatus()).isEqualTo(201);
        assertThat(json(permanent).path("data").path("link").path("expiresAt").isNull()).isTrue();
        assertThat(json(permanent).path("data").path("link").path("isPermanent").asBoolean()).isTrue();
    }

    @Test
    void quotaReflectsPoolAndVipCapacity() throws Exception {
        String access = register();
        create(access, "https://example.com/q1", null, "1M");
        create(access, "https://example.com/q2", null, "1M");
        Long userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, EMAIL);
        insertLink(userId, "t06deleted01", "https://example.com/q3", null, "DELETED", LocalDateTime.now());

        JsonNode free = json(get("/api/v1/links/quota", access)).path("data");
        assertThat(free.path("used").asLong()).isEqualTo(3);
        assertThat(free.path("capacity").asLong()).isEqualTo(100);
        assertThat(free.path("tier").asText()).isEqualTo("FREE");
        assertThat(free.path("restorableCount").asLong()).isEqualTo(1);

        makeVip();
        JsonNode vip = json(get("/api/v1/links/quota", access)).path("data");
        assertThat(vip.path("capacity").asLong()).isEqualTo(10000);
        assertThat(vip.path("tier").asText()).isEqualTo("VIP");
    }

    @Test
    void fullPoolReusesEarliestInvalidSlotAndClearsStats() throws Exception {
        String access = register();
        Long userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, EMAIL);
        LocalDateTime now = LocalDateTime.now();
        String candidateCode = "t06reuse0001";
        long candidateId = insertLink(userId, candidateCode, "https://example.com/old", now.minusDays(10), "ACTIVE", null);
        jdbcTemplate.update("INSERT INTO link_click_daily (link_id, stat_date, click_count) VALUES (?, CURRENT_DATE, 7)",
                candidateId);
        for (int i = 0; i < 99; i++) {
            insertLink(userId, "t06active" + i, "https://example.com/a" + i, now.plusDays(3), "ACTIVE", null);
        }

        MvcResult result = create(access, "https://example.com/new-target", null, "3M");
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode data = json(result).path("data");
        assertThat(data.path("reused").asBoolean()).isTrue();
        assertThat(data.path("reusedCode").asText()).isEqualTo(candidateCode);
        assertThat(data.path("notice").asText()).contains(candidateCode);

        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT target_url, status, click_count, renew_count, deleted_at FROM short_links WHERE code = ?",
                candidateCode);
        assertThat(row.get("target_url")).isEqualTo("https://example.com/new-target");
        assertThat(row.get("status")).isEqualTo("ACTIVE");
        assertThat(((Number) row.get("click_count")).longValue()).isZero();
        assertThat(((Number) row.get("renew_count")).intValue()).isZero();
        assertThat(row.get("deleted_at")).isNull();
        Integer daily = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM link_click_daily WHERE link_id = ?", Integer.class, candidateId);
        assertThat(daily).isZero();
        assertThat(redisTemplate.hasKey(RedisKeys.clickReset(candidateId))).isTrue();
    }

    @Test
    void fullPoolWithoutInvalidSlotReturns3004() throws Exception {
        String access = register();
        Long userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, EMAIL);
        LocalDateTime now = LocalDateTime.now();
        for (int i = 0; i < 100; i++) {
            insertLink(userId, "t06full" + i, "https://example.com/f" + i, now.plusDays(5), "ACTIVE", null);
        }

        assertBiz(create(access, "https://example.com/another", null, "1M"), 403, 3004);
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM short_links WHERE user_id = ?", Long.class, userId);
        assertThat(count).isEqualTo(100);
    }

    @Test
    void oneHundredConcurrentCreatesDoNotOversell() throws Exception {
        String access = register();
        int total = 101;
        ExecutorService executor = Executors.newFixedThreadPool(16);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Integer>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < total; i++) {
                final int index = i;
                futures.add(executor.submit(() -> {
                    start.await();
                    return create(access, "https://example.com/concurrent/" + index, null, "1M")
                            .getResponse().getStatus();
                }));
            }
            start.countDown();
            long created = 0;
            long rejected = 0;
            for (Future<Integer> future : futures) {
                int status = future.get(60, TimeUnit.SECONDS);
                if (status == 201) {
                    created++;
                } else if (status == 403) {
                    rejected++;
                }
            }
            assertThat(created).isEqualTo(100);
            assertThat(rejected).isEqualTo(1);
        } finally {
            executor.shutdownNow();
        }
        Long count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM short_links WHERE user_id = (SELECT id FROM users WHERE email = ?)",
                Long.class, EMAIL);
        assertThat(count).isEqualTo(100);
    }

    private void makeVip() {
        jdbcTemplate.update("UPDATE users SET vip_expire_at = ? WHERE email = ?",
                LocalDateTime.now().plusDays(1), EMAIL);
    }

    private String register() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", EMAIL, "password", PASSWORD))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return json(result).path("data").path("accessToken").asText();
    }

    private MvcResult create(String access, String targetUrl, String code, String expiry) throws Exception {
        Map<String, Object> body = new HashMap<>();
        body.put("targetUrl", targetUrl);
        body.put("expiry", expiry);
        if (code != null) {
            body.put("code", code);
        }
        return mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andReturn();
    }

    private MvcResult get(String url, String access) throws Exception {
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(url)
                        .header("Authorization", "Bearer " + access))
                .andReturn();
    }

    private void assertBiz(MvcResult result, int httpStatus, int code) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(httpStatus);
        assertThat(json(result).path("code").asInt()).isEqualTo(code);
    }

    private long insertLink(Long userId, String code, String targetUrl, LocalDateTime expiresAt,
                            String status, LocalDateTime deletedAt) {
        jdbcTemplate.update(
                "INSERT INTO short_links (user_id, code, target_url, status, expires_at, deleted_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)",
                userId, code, targetUrl, status, expiresAt, deletedAt);
        return jdbcTemplate.queryForObject("SELECT id FROM short_links WHERE code = ?", Long.class, code);
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
