package com.shortlink.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.payment.gateway.PaymentSignature;
import java.time.LocalDateTime;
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
 * T12 验收（渠道切换 / 回调分派）：三渠道按配置启用；alipay / wechat 验签通过后发放 VIP。
 */
@SpringBootTest(properties = {
        "payment.channels.alipay.enabled=true",
        "payment.channels.alipay.secret=test-secret",
        "payment.channels.alipay.gateway-url=https://sandbox.example.com/alipay",
        "payment.channels.wechat.enabled=true",
        "payment.channels.wechat.secret=test-secret",
        "payment.channels.wechat.gateway-url=https://sandbox.example.com/wechat"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentProviderIT {

    private static final String EMAIL = "t12-provider@short.example.com";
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
    void allThreeChannelsEnabledAndAlipayWechatCallbacksGrantVip() throws Exception {
        JsonNode channels = json(get("/api/v1/payment/channels")).path("data");
        assertThat(channels.size()).isEqualTo(3);

        String alipayOrder = createOrder("ALIPAY");
        JsonNode alipayParams = json(createOrderResponse("ALIPAY", alipayOrder)).path("data").path("payParams");
        assertThat(alipayParams.path("mode").asText()).isEqualTo("qrcode");

        String alipaySignature = PaymentSignature.sign("test-secret",
                PaymentSignature.canonical(alipayOrder, "19.90", "alipay-n1", "SUCCESS"));
        MvcResult alipayCallback = mockMvc.perform(post("/api/v1/payment/callback/alipay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "orderNo", alipayOrder, "result", "SUCCESS",
                                "notificationId", "alipay-n1", "amount", "19.90", "signature", alipaySignature))))
                .andReturn();
        assertThat(alipayCallback.getResponse().getStatus()).isEqualTo(200);
        assertThat(alipayCallback.getResponse().getContentAsString()).contains("success");
        assertThat(orderStatus(alipayOrder)).isEqualTo("PAID");
        assertThat(vipExpire()).isAfter(LocalDateTime.now().plusDays(29));

        String wechatOrder = createOrderForPlan("WECHAT", "VIP_YEARLY");
        String crossSignature = PaymentSignature.sign("test-secret",
                PaymentSignature.canonical(wechatOrder, "199.00", "cross-1", "SUCCESS"));
        MvcResult crossChannel = mockMvc.perform(post("/api/v1/payment/callback/alipay")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "orderNo", wechatOrder, "result", "SUCCESS",
                                "notificationId", "cross-1", "amount", "199.00", "signature", crossSignature))))
                .andReturn();
        assertThat(crossChannel.getResponse().getStatus()).isEqualTo(400);
        assertThat(orderStatus(wechatOrder)).isEqualTo("PENDING");

        String wechatSignature = PaymentSignature.sign("test-secret",
                PaymentSignature.canonical(wechatOrder, "199.00", "wechat-n1", "SUCCESS"));
        MvcResult wechatCallback = mockMvc.perform(post("/api/v1/payment/callback/wechat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of(
                                "orderNo", wechatOrder, "result", "SUCCESS",
                                "notificationId", "wechat-n1", "amount", "199.00", "signature", wechatSignature))))
                .andReturn();
        assertThat(wechatCallback.getResponse().getStatus()).isEqualTo(200);
        assertThat(orderStatus(wechatOrder)).isEqualTo("PAID");
        assertThat(vipExpire()).isAfter(LocalDateTime.now().plusDays(390));
    }

    private String createOrder(String provider) throws Exception {
        return createOrderForPlan(provider, "VIP_MONTHLY");
    }

    private String createOrderForPlan(String provider, String planCode) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("planCode", planCode, "provider", provider))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return json(result).path("data").path("orderNo").asText();
    }

    private MvcResult createOrderResponse(String provider, String orderNo) throws Exception {
        // 幂等：同套餐同渠道 PENDING 会返回原单
        return mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("planCode", "VIP_MONTHLY", "provider", provider))))
                .andReturn();
    }

    private String orderStatus(String orderNo) {
        return jdbcTemplate.queryForObject("SELECT status FROM orders WHERE order_no = ?", String.class, orderNo);
    }

    private LocalDateTime vipExpire() {
        return jdbcTemplate.queryForObject(
                "SELECT vip_expire_at FROM users WHERE id = ?", LocalDateTime.class, userId);
    }

    private MvcResult get(String url) {
        try {
            return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(url)).andReturn();
        } catch (Exception ex) {
            throw new IllegalStateException(ex);
        }
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private void clean() {
        jdbcTemplate.update("DELETE FROM payment_callbacks WHERE order_no IN "
                + "(SELECT order_no FROM orders WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't12-provider%'))");
        jdbcTemplate.update("DELETE FROM orders WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't12-provider%')");
        jdbcTemplate.update("DELETE FROM user_sessions WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't12-provider%')");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 't12-provider%'");
    }
}
