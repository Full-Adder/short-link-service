package com.shortlink.payment;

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
 * T12 验收 11：渠道不可用 / 超时 → 5001，订单仍为 PENDING。
 */
@SpringBootTest(properties = {
        "payment.channels.alipay.enabled=true",
        "payment.channels.alipay.secret=test-secret",
        "payment.channels.alipay.gateway-url=https://unavailable.example.com/alipay"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentUnavailableIT {

    private static final String EMAIL = "t12-unavailable@short.example.com";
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
    void setUp() throws Exception {
        clean();
        MvcResult register = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", EMAIL, "password", PASSWORD))))
                .andReturn();
        assertThat(register.getResponse().getStatus()).isEqualTo(201);
        access = json(register).path("data").path("accessToken").asText();
        userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, EMAIL);
    }

    @AfterEach
    void tearDown() {
        clean();
    }

    @Test
    void unavailableChannelReturns5001AndKeepsOrderPending() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("planCode", "VIP_MONTHLY", "provider", "ALIPAY"))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(503);
        assertThat(json(result).path("code").asInt()).isEqualTo(5001);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE user_id = ? AND status = 'PENDING'",
                Integer.class, userId)).isEqualTo(1);
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private void clean() {
        jdbcTemplate.update("DELETE FROM orders WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't12-unavailable%')");
        jdbcTemplate.update("DELETE FROM user_sessions WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't12-unavailable%')");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 't12-unavailable%'");
    }
}
