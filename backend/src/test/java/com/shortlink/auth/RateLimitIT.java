package com.shortlink.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.AfterEach;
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
 * T03 验收：登录 5 次/分/IP、注册 3 次/时/IP（此处用测试阈值 2 与 1 验证 429 + 1002）。
 */
@SpringBootTest(properties = {
        "sl.rate-limit.rules.login.limit=2",
        "sl.rate-limit.rules.register.limit=1"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RateLimitIT {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private final String clientIp = "10." + ThreadLocalRandom.current().nextInt(1, 250) + "."
            + ThreadLocalRandom.current().nextInt(1, 250) + "." + ThreadLocalRandom.current().nextInt(1, 250);

    @AfterEach
    void clean() {
        jdbcTemplate.update("DELETE FROM user_sessions WHERE user_id IN (SELECT id FROM users WHERE email LIKE 't03-rl-%')");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 't03-rl-%'");
    }

    @Test
    void loginIsRateLimitedPerIp() throws Exception {
        for (int i = 0; i < 2; i++) {
            MvcResult attempt = postFromIp("/api/v1/auth/login",
                    Map.of("email", "t03-rl-login@short.example.com", "password", "WrongPass1"));
            assertThat(attempt.getResponse().getStatus()).isEqualTo(401);
            assertThat(json(attempt).path("code").asInt()).isEqualTo(4004);
        }
        MvcResult limited = postFromIp("/api/v1/auth/login",
                Map.of("email", "t03-rl-login@short.example.com", "password", "WrongPass1"));
        assertThat(limited.getResponse().getStatus()).isEqualTo(429);
        assertThat(json(limited).path("code").asInt()).isEqualTo(1002);
        assertThat(limited.getResponse().getHeader("Retry-After")).isNotBlank();
    }

    @Test
    void registerIsRateLimitedPerIp() throws Exception {
        MvcResult first = postFromIp("/api/v1/auth/register",
                Map.of("email", "t03-rl-one@short.example.com", "password", "Str0ngPass1"));
        assertThat(first.getResponse().getStatus()).isEqualTo(201);

        MvcResult second = postFromIp("/api/v1/auth/register",
                Map.of("email", "t03-rl-two@short.example.com", "password", "Str0ngPass1"));
        assertThat(second.getResponse().getStatus()).isEqualTo(429);
        assertThat(json(second).path("code").asInt()).isEqualTo(1002);
    }

    private MvcResult postFromIp(String url, Object body) throws Exception {
        return mockMvc.perform(post(url)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body))
                        .with(request -> {
                            request.setRemoteAddr(clientIp);
                            return request;
                        }))
                .andReturn();
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
