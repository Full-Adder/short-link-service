package com.shortlink.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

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
 * T12 验收 12：下单 5 次/分钟（测试配置为 2 次）→ 429 / 1002。
 */
@SpringBootTest(properties = {"sl.rate-limit.rules.order.limit=2"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class OrderRateLimitIT {

    private static final String EMAIL = "t12-order-limit@short.example.com";
    private static final String PASSWORD = "Str0ngPass1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String access;

    @BeforeEach
    void setUp() throws Exception {
        clean();
        MvcResult register = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", EMAIL, "password", PASSWORD))))
                .andReturn();
        access = objectMapper.readTree(register.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();
    }

    @AfterEach
    void tearDown() {
        clean();
    }

    @Test
    void thirdOrderWithinWindowReturns429() throws Exception {
        assertThat(order().getResponse().getStatus()).isEqualTo(201);
        assertThat(order().getResponse().getStatus()).isIn(200, 201);
        MvcResult limited = order();
        assertThat(limited.getResponse().getStatus()).isEqualTo(429);
        assertThat(objectMapper.readTree(limited.getResponse().getContentAsString()).path("code").asInt())
                .isEqualTo(1002);
    }

    private MvcResult order() throws Exception {
        return mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("planCode", "VIP_MONTHLY", "provider", "VIRTUAL"))))
                .andReturn();
    }

    private void clean() {
        jdbcTemplate.update("DELETE FROM orders WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't12-order-limit%')");
        jdbcTemplate.update("DELETE FROM user_sessions WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't12-order-limit%')");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 't12-order-limit%'");
    }
}
