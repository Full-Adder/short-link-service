package com.shortlink.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T08 验收：续期（3 月档 / 窗口 / 次数 / 过期可续）、转永久（VIP + 随机码）、恢复（重设目标与有效期、池位不变）、可恢复列表。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LinkLifecycleIT {

    private static final String EMAIL = "t08-life@short.example.com";
    private static final String PASSWORD = "Str0ngPass1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String access;
    private Long userId;

    @BeforeEach
    @AfterEach
    void clean() {
        jdbcTemplate.update("DELETE FROM link_click_daily WHERE link_id IN "
                + "(SELECT id FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't08-%'))");
        jdbcTemplate.update("DELETE FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't08-%')");
        jdbcTemplate.update("DELETE FROM user_sessions WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't08-%')");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 't08-%'");
    }

    @Test
    void renewOnlyThreeMonthLinksWithinWindowAndTwice() throws Exception {
        register();
        String oneMonthCode = createLink("https://example.com/1m", "1M");
        long oneMonthId = linkId(oneMonthCode);
        assertBiz(post("/api/v1/links/" + oneMonthId + "/renew", Map.of()), 422, 3013);

        String threeMonthCode = createLink("https://example.com/3m", "3M");
        long threeMonthId = linkId(threeMonthCode);
        LocalDateTime original = LocalDateTime.now().plusDays(30).truncatedTo(ChronoUnit.SECONDS);
        jdbcTemplate.update("UPDATE short_links SET expires_at = ? WHERE id = ?", original, threeMonthId);
        assertBiz(post("/api/v1/links/" + threeMonthId + "/renew", Map.of()), 422, 3009);

        LocalDateTime inWindow = LocalDateTime.now().plusDays(10).truncatedTo(ChronoUnit.SECONDS);
        jdbcTemplate.update("UPDATE short_links SET expires_at = ? WHERE id = ?", inWindow, threeMonthId);
        MvcResult renewed = post("/api/v1/links/" + threeMonthId + "/renew", Map.of());
        assertThat(renewed.getResponse().getStatus()).isEqualTo(200);
        JsonNode data = json(renewed).path("data");
        assertThat(data.path("renewCount").asInt()).isEqualTo(1);
        assertThat(LocalDateTime.parse(data.path("expiresAt").asText().substring(0, 19)))
                .isEqualTo(inWindow.plusMonths(3));

        jdbcTemplate.update("UPDATE short_links SET renew_count = 2, expires_at = ? WHERE id = ?", inWindow, threeMonthId);
        assertBiz(post("/api/v1/links/" + threeMonthId + "/renew", Map.of()), 422, 3010);

        String expiredCode = "t08expired01";
        long expiredId = insertLink(expiredCode, "https://example.com/expired", LocalDateTime.now().minusDays(1),
                "ACTIVE", "3M", "RANDOM");
        assertThat(post("/api/v1/links/" + expiredId + "/renew", Map.of()).getResponse().getStatus()).isEqualTo(200);

        String longExpiredCode = "t08longexp01";
        long longExpiredId = insertLink(longExpiredCode, "https://example.com/long-expired",
                LocalDateTime.now().minusMonths(4), "ACTIVE", "3M", "RANDOM");
        MvcResult longRenew = post("/api/v1/links/" + longExpiredId + "/renew", Map.of());
        assertThat(longRenew.getResponse().getStatus()).isEqualTo(200);
        LocalDateTime renewedExpire = LocalDateTime.parse(
                json(longRenew).path("data").path("expiresAt").asText().substring(0, 19));
        assertThat(renewedExpire).isAfter(LocalDateTime.now().plusMonths(2).plusDays(25));

        long deletedId = insertLink("t08deleted01", "https://example.com/deleted", null,
                "DELETED", "3M", "RANDOM");
        assertBiz(post("/api/v1/links/" + deletedId + "/renew", Map.of()), 409, 3008);
    }

    @Test
    void makePermanentRequiresVipAndRandomCode() throws Exception {
        register();
        long randomId = linkId(createLink("https://example.com/random", "3M"));
        // C-M9：非 VIP 转永久应返回「不过期为 VIP 专属」3012，而非自定义码的 3011
        assertBiz(post("/api/v1/links/" + randomId + "/permanent", Map.of()), 403, 3012);

        makeVip();
        MvcResult permanent = post("/api/v1/links/" + randomId + "/permanent", Map.of());
        assertThat(permanent.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(permanent).path("data").path("expiresAt").isNull()).isTrue();
        assertThat(json(permanent).path("data").path("isPermanent").asBoolean()).isTrue();

        long customId = insertLink("t08custom01", "https://example.com/custom", LocalDateTime.now().plusDays(30),
                "ACTIVE", "3M", "CUSTOM");
        assertBiz(post("/api/v1/links/" + customId + "/permanent", Map.of()), 422, 3018);
    }

    @Test
    void restoreResetsTargetExpiryAndKeepsPoolUsage() throws Exception {
        register();
        String code = createLink("https://example.com/restore-old", "3M");
        long id = linkId(code);
        long usedBefore = quotaUsed();
        mockMvc.perform(delete("/api/v1/links/" + id).header("Authorization", "Bearer " + access));
        assertThat(quotaUsed()).isEqualTo(usedBefore);

        MvcResult restored = post("/api/v1/links/" + id + "/restore",
                Map.of("targetUrl", "https://example.com/restore-new", "expiry", "3M"));
        assertThat(restored.getResponse().getStatus()).isEqualTo(200);
        JsonNode data = json(restored).path("data");
        assertThat(data.path("targetUrl").asText()).isEqualTo("https://example.com/restore-new");
        assertThat(data.path("status").asText()).isEqualTo("ACTIVE");
        assertThat(data.path("renewCount").asInt()).isZero();
        assertThat(quotaUsed()).isEqualTo(usedBefore);

        assertBiz(post("/api/v1/links/" + id + "/restore",
                Map.of("targetUrl", "https://example.com/x", "expiry", "1M")), 409, 3008);
    }

    /**
     * C-M4 回归：并发续期必须串行化。行锁内重新读取后，第二个请求看到的是第一个请求
     * 已推进的 expires_at（+3 月，已不在 15 天窗口内）→ 必须被 3009 拒绝，
     * 而不是用锁前读到的旧 expires_at 覆盖第一次的结果。旧实现会两次都返回 200 但只续 3 个月。
     */
    @Test
    void concurrentRenewsAreSerializedAndSecondSeesUpdatedRow() throws Exception {
        register();
        String threeMonthCode = createLink("https://example.com/concurrent-renew", "3M");
        long threeMonthId = linkId(threeMonthCode);
        LocalDateTime inWindow = LocalDateTime.now().plusDays(10).truncatedTo(ChronoUnit.SECONDS);
        jdbcTemplate.update("UPDATE short_links SET expires_at = ? WHERE id = ?", inWindow, threeMonthId);

        java.util.concurrent.ExecutorService pool = java.util.concurrent.Executors.newFixedThreadPool(2);
        java.util.List<Integer> statuses = new java.util.ArrayList<>();
        try {
            java.util.List<java.util.concurrent.Future<MvcResult>> futures = new java.util.ArrayList<>();
            for (int i = 0; i < 2; i++) {
                futures.add(pool.submit(() -> post("/api/v1/links/" + threeMonthId + "/renew", Map.of())));
            }
            for (java.util.concurrent.Future<MvcResult> future : futures) {
                statuses.add(future.get().getResponse().getStatus());
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(statuses.stream().filter(s -> s == 200).count()).isEqualTo(1);
        assertThat(statuses.stream().filter(s -> s == 422).count()).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT renew_count FROM short_links WHERE id = ?", Integer.class, threeMonthId)).isEqualTo(1);
        LocalDateTime expiresAt = jdbcTemplate.queryForObject(
                "SELECT expires_at FROM short_links WHERE id = ?", LocalDateTime.class, threeMonthId);
        assertThat(expiresAt).isEqualTo(inWindow.plusMonths(3).truncatedTo(ChronoUnit.SECONDS));
    }

    @Test
    void restorableListContainsDeletedAndExpiredWithInvalidatedAt() throws Exception {
        register();
        long deletedId = insertLink("t08rdeleted1", "https://example.com/d", null, "DELETED", "3M", "RANDOM");
        jdbcTemplate.update("UPDATE short_links SET deleted_at = ? WHERE id = ?", LocalDateTime.now(), deletedId);
        long expiredId = insertLink("t08rexpired1", "https://example.com/e", LocalDateTime.now().minusDays(2),
                "ACTIVE", "1M", "RANDOM");
        insertLink("t08ractive01", "https://example.com/a", LocalDateTime.now().plusDays(2), "ACTIVE", "1M", "RANDOM");

        JsonNode data = json(get("/api/v1/links/restorable", access, Map.of("page", "1", "size", "1"))).path("data");
        assertThat(data.path("total").asLong()).isEqualTo(2);
        assertThat(data.path("list").size()).isEqualTo(1);
        assertThat(data.path("list").get(0).path("invalidatedAt").asText()).isNotBlank();

        JsonNode all = json(get("/api/v1/links/restorable", access, Map.of("page", "1", "size", "20"))).path("data");
        assertThat(all.path("list").size()).isEqualTo(2);
        assertThat(all.path("list").get(0).path("status").asText()).isIn("DELETED", "EXPIRED");
        assertThat(expiredId).isPositive();
    }

    private void register() throws Exception {
        MvcResult result = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", EMAIL, "password", PASSWORD))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        access = json(result).path("data").path("accessToken").asText();
        userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, EMAIL);
    }

    private void makeVip() {
        jdbcTemplate.update("UPDATE users SET vip_expire_at = ? WHERE id = ?",
                LocalDateTime.now().plusDays(1), userId);
    }

    private String createLink(String targetUrl, String expiry) throws Exception {
        MvcResult result = post("/api/v1/links", Map.of("targetUrl", targetUrl, "expiry", expiry));
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return json(result).path("data").path("link").path("code").asText();
    }

    private long insertLink(String code, String targetUrl, LocalDateTime expiresAt, String status,
                            String expiryType, String codeType) {
        jdbcTemplate.update(
                "INSERT INTO short_links (user_id, code, target_url, status, expires_at, expiry_type, code_type) "
                        + "VALUES (?, ?, ?, ?, ?, ?, ?)",
                userId, code, targetUrl, status, expiresAt, expiryType, codeType);
        return jdbcTemplate.queryForObject("SELECT id FROM short_links WHERE code = ?", Long.class, code);
    }

    private long linkId(String code) {
        return jdbcTemplate.queryForObject("SELECT id FROM short_links WHERE code = ?", Long.class, code);
    }

    private long quotaUsed() throws Exception {
        return json(get("/api/v1/links/quota", access, Map.of())).path("data").path("used").asLong();
    }

    private MvcResult post(String url, Map<String, Object> body) throws Exception {
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url)
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andReturn();
    }

    private MvcResult get(String url, String token, Map<String, String> params) throws Exception {
        var builder = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(url)
                .header("Authorization", "Bearer " + token);
        params.forEach(builder::param);
        return mockMvc.perform(builder).andReturn();
    }

    private void assertBiz(MvcResult result, int httpStatus, int code) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(httpStatus);
        assertThat(json(result).path("code").asInt()).isEqualTo(code);
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
