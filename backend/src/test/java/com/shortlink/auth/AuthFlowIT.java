package com.shortlink.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.auth.service.RefreshTokenCodec;
import com.shortlink.auth.service.TokenVersionService;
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
 * T03 验收：注册 / 登录 / 刷新轮换 / 登出 / tokenVersion 失效 / 封禁 / 错误码。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AuthFlowIT {

    private static final String EMAIL = "t03-auth@short.example.com";
    private static final String PASSWORD = "Str0ngPass1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private TokenVersionService tokenVersionService;

    @Autowired
    private RefreshTokenCodec refreshTokenCodec;

    @BeforeEach
    @AfterEach
    void clean() {
        jdbcTemplate.update("DELETE FROM user_sessions WHERE user_id IN (SELECT id FROM users WHERE email LIKE 't03-%')");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 't03-%'");
    }

    @Test
    void registerLoginRefreshAndLogoutFlow() throws Exception {
        MvcResult register = postJson("/api/v1/auth/register",
                Map.of("email", EMAIL.toUpperCase(), "password", PASSWORD), null);
        assertThat(register.getResponse().getStatus()).isEqualTo(201);
        JsonNode body = json(register);
        assertThat(body.path("code").asInt()).isZero();
        String access = body.path("data").path("accessToken").asText();
        String refresh = body.path("data").path("refreshToken").asText();
        assertThat(access).isNotBlank();
        assertThat(body.path("data").path("expiresIn").asLong()).isEqualTo(7200);
        assertThat(body.path("data").path("user").path("email").asText()).isEqualTo(EMAIL);

        String dbEmail = jdbcTemplate.queryForObject("SELECT email FROM users WHERE email = ?", String.class, EMAIL);
        assertThat(dbEmail).isEqualTo(EMAIL);
        String passwordHash = jdbcTemplate.queryForObject(
                "SELECT password_hash FROM users WHERE email = ?", String.class, EMAIL);
        assertThat(passwordHash).startsWith("$2");
        String tokenHash = jdbcTemplate.queryForObject(
                "SELECT token_hash FROM user_sessions WHERE user_id = (SELECT id FROM users WHERE email = ?)",
                String.class, EMAIL);
        assertThat(tokenHash).isEqualTo(refreshTokenCodec.sha256(refresh));

        MvcResult login = postJson("/api/v1/auth/login", Map.of("email", EMAIL, "password", PASSWORD), null);
        assertThat(login.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(login).path("code").asInt()).isZero();

        MvcResult refreshed = postJson("/api/v1/auth/refresh", Map.of("refreshToken", refresh), null);
        assertThat(refreshed.getResponse().getStatus()).isEqualTo(200);
        JsonNode refreshedBody = json(refreshed);
        String newAccess = refreshedBody.path("data").path("accessToken").asText();
        String newRefresh = refreshedBody.path("data").path("refreshToken").asText();
        assertThat(newRefresh).isNotEqualTo(refresh);

        MvcResult reuseOldRefresh = postJson("/api/v1/auth/refresh", Map.of("refreshToken", refresh), null);
        assertThat(reuseOldRefresh.getResponse().getStatus()).isEqualTo(401);
        assertThat(json(reuseOldRefresh).path("code").asInt()).isEqualTo(2001);

        MvcResult logout = postJson("/api/v1/auth/logout", Map.of("refreshToken", newRefresh), newAccess);
        assertThat(logout.getResponse().getStatus()).isEqualTo(200);
        MvcResult afterLogout = postJson("/api/v1/auth/refresh", Map.of("refreshToken", newRefresh), null);
        assertThat(afterLogout.getResponse().getStatus()).isEqualTo(401);
        assertThat(json(afterLogout).path("code").asInt()).isEqualTo(2001);
    }

    @Test
    void duplicateEmailIsRejectedCaseInsensitively() throws Exception {
        assertThat(postJson("/api/v1/auth/register",
                Map.of("email", EMAIL, "password", PASSWORD), null).getResponse().getStatus()).isEqualTo(201);
        MvcResult duplicate = postJson("/api/v1/auth/register",
                Map.of("email", EMAIL.toUpperCase(), "password", PASSWORD), null);
        assertThat(duplicate.getResponse().getStatus()).isEqualTo(409);
        assertThat(json(duplicate).path("code").asInt()).isEqualTo(4003);
    }

    @Test
    void weakPasswordReturnsValidationError() throws Exception {
        MvcResult result = postJson("/api/v1/auth/register",
                Map.of("email", EMAIL, "password", "short"), null);
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        JsonNode body = json(result);
        assertThat(body.path("code").asInt()).isEqualTo(4001);
        assertThat(body.path("data").path("errors").get(0).path("field").asText()).isEqualTo("password");
    }

    @Test
    void wrongPasswordAndBannedLoginRules() throws Exception {
        postJson("/api/v1/auth/register", Map.of("email", EMAIL, "password", PASSWORD), null);

        MvcResult wrong = postJson("/api/v1/auth/login",
                Map.of("email", EMAIL, "password", "WrongPass1"), null);
        assertThat(wrong.getResponse().getStatus()).isEqualTo(401);
        assertThat(json(wrong).path("code").asInt()).isEqualTo(4004);

        jdbcTemplate.update("UPDATE users SET status = 'BANNED' WHERE email = ?", EMAIL);
        MvcResult banned = postJson("/api/v1/auth/login",
                Map.of("email", EMAIL, "password", PASSWORD), null);
        assertThat(banned.getResponse().getStatus()).isEqualTo(403);
        assertThat(json(banned).path("code").asInt()).isEqualTo(2003);
    }

    @Test
    void tokenVersionChangeInvalidatesAccessToken() throws Exception {
        MvcResult register = postJson("/api/v1/auth/register",
                Map.of("email", EMAIL, "password", PASSWORD), null);
        String access = json(register).path("data").path("accessToken").asText();
        Long userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, EMAIL);

        jdbcTemplate.update("UPDATE users SET token_version = token_version + 1 WHERE id = ?", userId);
        tokenVersionService.invalidate(userId);

        MvcResult logout = postJson("/api/v1/auth/logout", Map.of(), access);
        assertThat(logout.getResponse().getStatus()).isEqualTo(401);
        assertThat(json(logout).path("code").asInt()).isEqualTo(2001);
    }

    @Test
    void missingOrMalformedTokenIsUnauthorized() throws Exception {
        MvcResult missing = postJson("/api/v1/auth/logout", Map.of(), null);
        assertThat(missing.getResponse().getStatus()).isEqualTo(401);
        assertThat(json(missing).path("code").asInt()).isEqualTo(2001);

        MvcResult malformed = postJson("/api/v1/auth/logout", Map.of(), "not-a-jwt");
        assertThat(malformed.getResponse().getStatus()).isEqualTo(401);
        assertThat(json(malformed).path("code").asInt()).isEqualTo(2001);
    }

    private MvcResult postJson(String url, Object body, String accessToken) throws Exception {
        var builder = post(url)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(body));
        if (accessToken != null) {
            builder.header("Authorization", "Bearer " + accessToken);
        }
        return mockMvc.perform(builder).andReturn();
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
