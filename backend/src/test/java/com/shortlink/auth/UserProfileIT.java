package com.shortlink.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;

/**
 * T04 验收：GET/PATCH /users/me、改密（旧密码、tokenVersion、其他会话失效）、#5 vip/pool 字段。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class UserProfileIT {

    private static final String EMAIL = "t04-profile@short.example.com";
    private static final String PASSWORD = "Str0ngPass1";
    private static final String NEW_PASSWORD = "NewStr0ng1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    @AfterEach
    void clean() {
        jdbcTemplate.update("DELETE FROM short_links WHERE user_id IN (SELECT id FROM users WHERE email LIKE 't04-%')");
        jdbcTemplate.update("DELETE FROM user_sessions WHERE user_id IN (SELECT id FROM users WHERE email LIKE 't04-%')");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 't04-%'");
    }

    @Test
    void profileReturnsBaseFieldsAndEmptyPool() throws Exception {
        String access = register();
        MvcResult result = doGet("/api/v1/users/me", access);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode data = json(result).path("data");

        assertThat(data.path("email").asText()).isEqualTo(EMAIL);
        assertThat(data.path("role").asText()).isEqualTo("USER");
        assertThat(data.path("createdAt").asText()).isNotBlank();
        assertThat(data.path("vip").path("isVip").asBoolean()).isFalse();
        assertThat(data.path("vip").path("expireAt").isNull()).isTrue();
        assertThat(data.path("pool").path("used").asLong()).isZero();
        assertThat(data.path("pool").path("capacity").asLong()).isEqualTo(100);
        assertThat(data.path("pool").path("tier").asText()).isEqualTo("FREE");
        assertThat(data.path("pool").path("restorableCount").asLong()).isZero();
    }

    @Test
    void nicknameCanBeUpdatedAndValidated() throws Exception {
        String access = register();

        MvcResult updated = doPatch("/api/v1/users/me", Map.of("nickname", "Alice"), access);
        assertThat(updated.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(updated).path("data").path("nickname").asText()).isEqualTo("Alice");
        assertThat(json(doGet("/api/v1/users/me", access)).path("data").path("nickname").asText()).isEqualTo("Alice");

        MvcResult blank = doPatch("/api/v1/users/me", Map.of("nickname", "   "), access);
        assertThat(blank.getResponse().getStatus()).isEqualTo(400);
        assertThat(json(blank).path("code").asInt()).isEqualTo(4001);
        assertThat(json(blank).path("data").path("errors").get(0).path("field").asText()).isEqualTo("nickname");

        MvcResult tooLong = doPatch("/api/v1/users/me", Map.of("nickname", "a".repeat(21)), access);
        assertThat(tooLong.getResponse().getStatus()).isEqualTo(400);
        assertThat(json(tooLong).path("data").path("errors").get(0).path("field").asText()).isEqualTo("nickname");
    }

    @Test
    void changingPasswordInvalidatesOtherSessionsAndTokenVersion() throws Exception {
        String accessA1 = register();
        String refreshA1 = lastRefreshToken;
        String accessA2 = login();
        String refreshA2 = lastRefreshToken;

        MvcResult wrongOld = doPut("/api/v1/users/me/password",
                Map.of("oldPassword", "WrongPass1", "newPassword", NEW_PASSWORD), accessA1);
        assertThat(wrongOld.getResponse().getStatus()).isEqualTo(401);
        assertThat(json(wrongOld).path("code").asInt()).isEqualTo(4004);

        MvcResult changed = doPut("/api/v1/users/me/password",
                Map.of("oldPassword", PASSWORD, "newPassword", NEW_PASSWORD), accessA1);
        assertThat(changed.getResponse().getStatus()).isEqualTo(200);

        // 旧 access 全部失效（tokenVersion 递增）
        MvcResult staleAccess = doGet("/api/v1/users/me", accessA1);
        assertThat(staleAccess.getResponse().getStatus()).isEqualTo(401);
        assertThat(json(staleAccess).path("code").asInt()).isEqualTo(2001);

        // 其他会话的 refresh 被吊销
        MvcResult otherRefresh = doPost("/api/v1/auth/refresh", Map.of("refreshToken", refreshA2), null);
        assertThat(otherRefresh.getResponse().getStatus()).isEqualTo(401);
        assertThat(json(otherRefresh).path("code").asInt()).isEqualTo(2001);

        // 当前会话的 refresh 仍可用，换取新 access
        MvcResult currentRefresh = doPost("/api/v1/auth/refresh", Map.of("refreshToken", refreshA1), null);
        assertThat(currentRefresh.getResponse().getStatus()).isEqualTo(200);
        String newAccess = json(currentRefresh).path("data").path("accessToken").asText();
        assertThat(doGet("/api/v1/users/me", newAccess).getResponse().getStatus()).isEqualTo(200);

        // 旧密码不能登录，新密码可以
        assertThat(doPost("/api/v1/auth/login", Map.of("email", EMAIL, "password", PASSWORD), null)
                .getResponse().getStatus()).isEqualTo(401);
        assertThat(doPost("/api/v1/auth/login", Map.of("email", EMAIL, "password", NEW_PASSWORD), null)
                .getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void profileDerivesVipAndPoolFromDatabase() throws Exception {
        String access = register();
        Long userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, EMAIL);
        LocalDateTime now = LocalDateTime.now();
        jdbcTemplate.update("UPDATE users SET vip_expire_at = ? WHERE id = ?", now.plusDays(1), userId);

        String suffix = Long.toString(ThreadLocalRandom.current().nextLong(1_000_000));
        insertLink(userId, "t04a" + suffix, "ACTIVE", now.plusDays(1), null);
        insertLink(userId, "t04b" + suffix, "DELETED", null, now);
        insertLink(userId, "t04c" + suffix, "ACTIVE", now.minusDays(1), null);

        JsonNode data = json(doGet("/api/v1/users/me", access)).path("data");
        assertThat(data.path("vip").path("isVip").asBoolean()).isTrue();
        assertThat(data.path("vip").path("expireAt").asText()).isNotBlank();
        assertThat(data.path("pool").path("capacity").asLong()).isEqualTo(10000);
        assertThat(data.path("pool").path("tier").asText()).isEqualTo("VIP");
        assertThat(data.path("pool").path("used").asLong()).isEqualTo(3);
        assertThat(data.path("pool").path("restorableCount").asLong()).isEqualTo(2);
    }

    @Test
    void profileRequiresToken() throws Exception {
        MvcResult result = doGet("/api/v1/users/me", null);
        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(json(result).path("code").asInt()).isEqualTo(2001);
    }

    private String lastRefreshToken;

    private String register() throws Exception {
        MvcResult result = doPost("/api/v1/auth/register",
                Map.of("email", EMAIL, "password", PASSWORD), null);
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        JsonNode data = json(result).path("data");
        lastRefreshToken = data.path("refreshToken").asText();
        return data.path("accessToken").asText();
    }

    private String login() throws Exception {
        MvcResult result = doPost("/api/v1/auth/login",
                Map.of("email", EMAIL, "password", PASSWORD), null);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode data = json(result).path("data");
        lastRefreshToken = data.path("refreshToken").asText();
        return data.path("accessToken").asText();
    }

    private void insertLink(Long userId, String code, String status, LocalDateTime expiresAt, LocalDateTime deletedAt) {
        jdbcTemplate.update(
                "INSERT INTO short_links (user_id, code, target_url, status, expires_at, deleted_at) "
                        + "VALUES (?, ?, 'https://example.com/t04', ?, ?, ?)",
                userId, code, status, expiresAt, deletedAt);
    }

    private MvcResult doGet(String url, String accessToken) throws Exception {
        return perform(MockMvcRequestBuilders.get(url), accessToken);
    }

    private MvcResult doPost(String url, Object body, String accessToken) throws Exception {
        return perform(MockMvcRequestBuilders.post(url).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)), accessToken);
    }

    private MvcResult doPatch(String url, Object body, String accessToken) throws Exception {
        return perform(MockMvcRequestBuilders.patch(url).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)), accessToken);
    }

    private MvcResult doPut(String url, Object body, String accessToken) throws Exception {
        return perform(MockMvcRequestBuilders.put(url).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body)), accessToken);
    }

    private MvcResult perform(MockHttpServletRequestBuilder builder, String accessToken) throws Exception {
        if (accessToken != null) {
            builder.header("Authorization", "Bearer " + accessToken);
        }
        return mockMvc.perform(builder).andReturn();
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
