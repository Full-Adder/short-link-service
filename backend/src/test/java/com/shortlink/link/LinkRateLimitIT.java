package com.shortlink.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
 * T06 验收：创建短链 10 次/分钟/用户（测试阈值 2）。
 */
@SpringBootTest(properties = {
        "sl.rate-limit.rules.create.limit=2",
        "sl.rate-limit.rules.create.window=PT1M",
        "sl.rate-limit.rules.create.dimension=USER"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class LinkRateLimitIT {

    private static final String EMAIL = "t06-rate@short.example.com";
    private static final String PASSWORD = "Str0ngPass1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String accessToken;

    @BeforeEach
    void setUp() throws Exception {
        clean();
        MvcResult register = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", EMAIL, "password", PASSWORD))))
                .andReturn();
        assertThat(register.getResponse().getStatus()).isEqualTo(201);
        accessToken = json(register).path("data").path("accessToken").asText();
    }

    @AfterEach
    void tearDown() {
        clean();
    }

    @Test
    void createIsRateLimitedPerUser() throws Exception {
        assertThat(create("https://example.com/rl-1").getResponse().getStatus()).isEqualTo(201);
        assertThat(create("https://example.com/rl-2").getResponse().getStatus()).isEqualTo(201);

        MvcResult limited = create("https://example.com/rl-3");
        assertThat(limited.getResponse().getStatus()).isEqualTo(429);
        assertThat(json(limited).path("code").asInt()).isEqualTo(1002);
    }

    private MvcResult create(String targetUrl) throws Exception {
        return mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + accessToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("targetUrl", targetUrl, "expiry", "1M"))))
                .andReturn();
    }

    private void clean() {
        jdbcTemplate.update("DELETE FROM link_click_daily WHERE link_id IN "
                + "(SELECT id FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't06-%'))");
        jdbcTemplate.update("DELETE FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't06-%')");
        jdbcTemplate.update("DELETE FROM user_sessions WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't06-%')");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 't06-%'");
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
