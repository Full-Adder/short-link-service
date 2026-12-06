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
 * T12 验收 11：渠道不可用 → 5001。C-M2：该订单必须被置 CLOSED，否则之后的下单会被幂等逻辑命中反复失败。
 */
@SpringBootTest(properties = {
        "payment.channels.alipay.enabled=true",
        "payment.channels.alipay.secret=test-secret",
        "payment.channels.alipay.gateway-url=https://sandbox.example.com/alipay",
        "payment.channels.alipay.available=false"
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
                "SELECT COUNT(*) FROM orders WHERE user_id = ? AND status = 'CLOSED' AND closed_at IS NOT NULL",
                Integer.class, userId)).isEqualTo(1);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE user_id = ? AND status = 'PENDING'",
                Integer.class, userId)).isZero();
    }

    /** 回归：渠道恢复后，用户再次下单不能复用那张「渠道不可用时创建」的订单。 */
    @Test
    void nextOrderAfterChannelFailureCreatesNewOrder() throws Exception {
        mockMvc.perform(post("/api/v1/orders")
                .header("Authorization", "Bearer " + access)
                .contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("planCode", "VIP_MONTHLY", "provider", "ALIPAY"))))
                .andReturn();
        jdbcTemplate.update("UPDATE orders SET status = 'CLOSED', closed_at = NOW() WHERE user_id = ?", userId);

        // 用 VIRTUAL 渠道作为「已恢复」的渠道再下一次单，必须创建新订单而不是复用旧的
        MvcResult second = mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("planCode", "VIP_MONTHLY", "provider", "VIRTUAL"))))
                .andReturn();
        assertThat(second.getResponse().getStatus()).isEqualTo(201);
        String status = jdbcTemplate.queryForObject(
                "SELECT status FROM orders WHERE user_id = ? AND provider = 'VIRTUAL'", String.class, userId);
        assertThat(status).isEqualTo("PENDING");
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
