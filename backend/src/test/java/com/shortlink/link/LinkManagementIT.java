package com.shortlink.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.infra.cache.RedisKeys;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;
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
 * T07 验收：列表四态 / 关键词 / 分页、详情错误码、修改边界、逻辑删除与缓存失效。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LinkManagementIT {

    private static final String EMAIL = "t07-mgmt@short.example.com";
    private static final String OTHER_EMAIL = "t07-other@short.example.com";
    private static final String PASSWORD = "Str0ngPass1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    private String access;
    private Long userId;

    @BeforeEach
    @AfterEach
    void clean() {
        jdbcTemplate.update("DELETE FROM link_click_daily WHERE link_id IN "
                + "(SELECT id FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't07-%'))");
        jdbcTemplate.update("DELETE FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't07-%')");
        jdbcTemplate.update("DELETE FROM user_sessions WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't07-%')");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 't07-%'");
    }

    @Test
    void listFiltersByFourStatesAndPaginates() throws Exception {
        register();
        LocalDateTime now = LocalDateTime.now();
        long active1 = insertLink(userId, "t07active01", "https://example.com/a1", now.plusDays(3), "ACTIVE", null);
        insertLink(userId, "t07active02", "https://example.com/a2", now.plusDays(3), "ACTIVE", null);
        insertLink(userId, "t07active03", "https://example.com/a3", now.plusDays(3), "ACTIVE", null);
        insertLink(userId, "t07paused01", "https://example.com/p1", now.plusDays(3), "PAUSED", null);
        insertLink(userId, "t07expired1", "https://example.com/e1", now.minusDays(1), "ACTIVE", null);
        insertLink(userId, "t07deleted1", "https://example.com/d1", null, "DELETED", now);

        assertThat(list("ACTIVE", null, 1, 20).path("total").asLong()).isEqualTo(3);
        assertThat(list("PAUSED", null, 1, 20).path("total").asLong()).isEqualTo(1);
        assertThat(list("EXPIRED", null, 1, 20).path("total").asLong()).isEqualTo(1);
        assertThat(list("DELETED", null, 1, 20).path("total").asLong()).isEqualTo(1);
        assertThat(list("ACTIVE", null, 1, 20).path("list").get(0).path("status").asText()).isEqualTo("ACTIVE");
        assertThat(list("EXPIRED", null, 1, 20).path("list").get(0).path("code").asText()).isEqualTo("t07expired1");

        JsonNode page1 = list("ACTIVE", null, 1, 2);
        assertThat(page1.path("page").asLong()).isEqualTo(1);
        assertThat(page1.path("size").asLong()).isEqualTo(2);
        assertThat(page1.path("list").size()).isEqualTo(2);
        JsonNode page2 = list("ACTIVE", null, 2, 2);
        assertThat(page2.path("list").size()).isEqualTo(1);
        assertThat(page1.path("total").asLong()).isEqualTo(3);
        assertThat(active1).isPositive();
    }

    @Test
    void keywordMatchesCodePrefixAndTargetUrlPrefix() throws Exception {
        register();
        LocalDateTime now = LocalDateTime.now();
        insertLink(userId, "t07keyworda", "https://example.com/other", now.plusDays(3), "ACTIVE", null);
        insertLink(userId, "t07zzz", "https://example.com/keyword/target", now.plusDays(3), "ACTIVE", null);

        assertThat(list("ACTIVE", "t07key", 1, 20).path("total").asLong()).isEqualTo(1);
        JsonNode byTarget = list("ACTIVE", "https://example.com/keyword", 1, 20);
        assertThat(byTarget.path("total").asLong()).isEqualTo(1);
        assertThat(byTarget.path("list").get(0).path("code").asText()).isEqualTo("t07zzz");
    }

    @Test
    void detailEnforcesOwnershipAndStateErrors() throws Exception {
        register();
        Long otherUserId = registerOther();
        LocalDateTime now = LocalDateTime.now();
        long activeId = insertLink(userId, "t07detail01", "https://example.com/d", now.plusDays(3), "ACTIVE", null);
        long expiredId = insertLink(userId, "t07detail02", "https://example.com/e", now.minusDays(1), "ACTIVE", null);
        long deletedId = insertLink(userId, "t07detail03", "https://example.com/x", null, "DELETED", now);
        long otherId = insertLink(otherUserId, "t07other01", "https://example.com/o", now.plusDays(3), "ACTIVE", null);

        assertThat(detail(activeId).getResponse().getStatus()).isEqualTo(200);
        assertBiz(detail(otherId), 404, 2004);
        assertBiz(detail(expiredId), 410, 3006);
        assertBiz(detail(deletedId), 410, 3007);
    }

    @Test
    void updateOnlyAllowedFieldsAndInvalidatesCache() throws Exception {
        register();
        String code = createLink("https://example.com/old", "1M");
        long id = jdbcTemplate.queryForObject("SELECT id FROM short_links WHERE code = ?", Long.class, code);
        redisTemplate.opsForValue().set(RedisKeys.link(code), "cached");

        Map<String, Object> body = new HashMap<>();
        body.put("targetUrl", "https://example.com/new");
        body.put("remark", "改版后");
        body.put("enabled", false);
        MvcResult updated = patchLink(id, body);
        assertThat(updated.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(updated).path("data").path("status").asText()).isEqualTo("PAUSED");
        assertThat(json(updated).path("data").path("targetUrl").asText()).isEqualTo("https://example.com/new");
        assertThat(json(updated).path("data").path("remark").asText()).isEqualTo("改版后");
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT target_url, remark, status FROM short_links WHERE id = ?", id);
        assertThat(row.get("status")).isEqualTo("PAUSED");
        assertThat(redisTemplate.hasKey(RedisKeys.link(code))).isFalse();

        assertThat(patchLink(id, Map.of("enabled", true)).getResponse().getStatus()).isEqualTo(200);
        assertThat(json(patchLink(id, Map.of("enabled", true))).path("data").path("status").asText()).isEqualTo("ACTIVE");

        assertBiz(patchLink(id, Map.of("code", "newcode99")), 400, 4001);
        assertBiz(patchLink(id, Map.of("expiry", "3M")), 400, 4001);
        assertBiz(patchLink(id, Map.of()), 400, 4001);
        assertBiz(patchLink(id, Map.of("targetUrl", "ftp://bad")), 400, 4002);

        deleteLink(id);
        assertBiz(patchLink(id, Map.of("remark", "x")), 409, 3008);
    }

    @Test
    void deleteIsLogicalAndIdempotent() throws Exception {
        register();
        String code = createLink("https://example.com/delete", "1M");
        long id = jdbcTemplate.queryForObject("SELECT id FROM short_links WHERE code = ?", Long.class, code);
        redisTemplate.opsForValue().set(RedisKeys.link(code), "cached");

        assertThat(deleteLink(id).getResponse().getStatus()).isEqualTo(200);
        Map<String, Object> row = jdbcTemplate.queryForMap(
                "SELECT status, deleted_at FROM short_links WHERE id = ?", id);
        assertThat(row.get("status")).isEqualTo("DELETED");
        assertThat(row.get("deleted_at")).isNotNull();
        assertThat(redisTemplate.hasKey(RedisKeys.link(code))).isFalse();
        assertThat(list("DELETED", null, 1, 20).path("total").asLong()).isEqualTo(1);

        assertBiz(deleteLink(id), 409, 3008);
    }

    @Test
    void vipExpiredPermanentLinkIsDerivedAsPaused() throws Exception {
        register();
        long id = insertLink(userId, "t07permanent1", "https://example.com/p", null, "ACTIVE", null);

        assertThat(list("ACTIVE", null, 1, 20).path("total").asLong()).isZero();
        assertThat(list("PAUSED", null, 1, 20).path("total").asLong()).isEqualTo(1);
        assertThat(json(detail(id)).path("data").path("status").asText()).isEqualTo("PAUSED");

        jdbcTemplate.update("UPDATE users SET vip_expire_at = ? WHERE id = ?",
                LocalDateTime.now().plusDays(1), userId);
        assertThat(list("ACTIVE", null, 1, 20).path("total").asLong()).isEqualTo(1);
        assertThat(list("PAUSED", null, 1, 20).path("total").asLong()).isZero();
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

    private Long registerOther() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", OTHER_EMAIL, "password", PASSWORD))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, OTHER_EMAIL);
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

    private JsonNode list(String status, String keyword, int page, int size) throws Exception {
        var builder = get("/api/v1/links")
                .header("Authorization", "Bearer " + access)
                .param("status", status).param("page", Integer.toString(page)).param("size", Integer.toString(size));
        if (keyword != null) {
            builder.param("keyword", keyword);
        }
        return json(mockMvc.perform(builder).andReturn()).path("data");
    }

    private MvcResult detail(long id) throws Exception {
        return mockMvc.perform(get("/api/v1/links/" + id).header("Authorization", "Bearer " + access)).andReturn();
    }

    private MvcResult patchLink(long id, Map<String, Object> body) throws Exception {
        return mockMvc.perform(patch("/api/v1/links/" + id)
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andReturn();
    }

    private MvcResult deleteLink(long id) throws Exception {
        return mockMvc.perform(delete("/api/v1/links/" + id).header("Authorization", "Bearer " + access)).andReturn();
    }

    private long insertLink(Long ownerId, String code, String targetUrl, LocalDateTime expiresAt,
                            String status, LocalDateTime deletedAt) {
        jdbcTemplate.update(
                "INSERT INTO short_links (user_id, code, target_url, status, expires_at, deleted_at) "
                        + "VALUES (?, ?, ?, ?, ?, ?)",
                ownerId, code, targetUrl, status, expiresAt, deletedAt);
        return jdbcTemplate.queryForObject("SELECT id FROM short_links WHERE code = ?", Long.class, code);
    }

    private void assertBiz(MvcResult result, int httpStatus, int code) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(httpStatus);
        assertThat(json(result).path("code").asInt()).isEqualTo(code);
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
