package com.shortlink.payment;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class PaymentIT {

    private static final String EMAIL = "t12-pay@short.example.com";
    private static final String OTHER_EMAIL = "t12-other@short.example.com";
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
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", EMAIL, "password", PASSWORD))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        access = json(result).path("data").path("accessToken").asText();
        userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, EMAIL);
    }

    @AfterEach
    void tearDown() {
        clean();
    }

    @Test
    void plansAndVirtualOrderAndIdempotency() throws Exception {
        JsonNode plans = json(get("/api/v1/plans", null)).path("data");
        assertThat(plans.size()).isEqualTo(2);
        assertThat(plans.get(0).path("price").asText()).isEqualTo("19.90");
        assertThat(plans.get(1).path("price").asText()).isEqualTo("199.00");

        JsonNode channels = json(get("/api/v1/payment/channels", null)).path("data");
        assertThat(channels.size()).isEqualTo(1);
        assertThat(channels.get(0).path("provider").asText()).isEqualTo("VIRTUAL");

        MvcResult created = createOrder("VIP_YEARLY", "VIRTUAL");
        assertThat(created.getResponse().getStatus()).isEqualTo(201);
        JsonNode order = json(created).path("data");
        String orderNo = order.path("orderNo").asText();
        assertThat(orderNo).startsWith("SL");
        assertThat(order.path("amount").asText()).isEqualTo("199.00");
        assertThat(order.path("status").asText()).isEqualTo("PENDING");
        assertThat(order.path("payParams").path("mode").asText()).isEqualTo("virtual");

        MvcResult duplicate = createOrder("VIP_YEARLY", "VIRTUAL");
        assertThat(duplicate.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(duplicate).path("data").path("orderNo").asText()).isEqualTo(orderNo);

        assertBiz(createOrder("VIP_YEARLY", "ALIPAY"), 400, 4001);
    }

    @Test
    void virtualCallbackGrantsVipAndIsIdempotent() throws Exception {
        String orderNo = json(createOrder("VIP_YEARLY", "VIRTUAL")).path("data").path("orderNo").asText();
        LocalDateTime before = LocalDateTime.now();

        MvcResult callback = callback("virtual", Map.of(
                "orderNo", orderNo, "result", "SUCCESS", "notificationId", "n1", "amount", "199.00"));
        assertThat(callback.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(callback).path("code").asInt()).isZero();

        assertThat(orderStatus(orderNo)).isEqualTo("PAID");
        LocalDateTime vipExpireAt = jdbcTemplate.queryForObject(
                "SELECT vip_expire_at FROM users WHERE id = ?", LocalDateTime.class, userId);
        assertThat(vipExpireAt).isAfter(before.plusDays(364));

        MvcResult replay = callback("virtual", Map.of(
                "orderNo", orderNo, "result", "SUCCESS", "notificationId", "n1", "amount", "199.00"));
        assertThat(replay.getResponse().getStatus()).isEqualTo(200);
        assertThat(callbackCount(orderNo)).isEqualTo(1);
        assertThat(vipExpire()).isEqualTo(vipExpireAt);

        MvcResult another = callback("virtual", Map.of(
                "orderNo", orderNo, "result", "SUCCESS", "notificationId", "n2", "amount", "199.00"));
        assertThat(another.getResponse().getStatus()).isEqualTo(200);
        assertThat(callbackResult(orderNo)).isEqualTo("DUPLICATE");
        assertThat(vipExpire()).isEqualTo(vipExpireAt);
    }

    @Test
    void amountMismatchIsRejectedAndOrderUnchanged() throws Exception {
        String orderNo = json(createOrder("VIP_MONTHLY", "VIRTUAL")).path("data").path("orderNo").asText();

        MvcResult mismatch = callback("virtual", Map.of(
                "orderNo", orderNo, "result", "SUCCESS", "notificationId", "n3", "amount", "1.00"));
        assertThat(mismatch.getResponse().getStatus()).isEqualTo(400);
        assertThat(json(mismatch).path("code").asInt()).isEqualTo(3017);
        assertThat(orderStatus(orderNo)).isEqualTo("PENDING");
        assertThat(callbackResult(orderNo)).isEqualTo("REJECTED");
        assertThat(jdbcTemplate.queryForObject(
                "SELECT vip_expire_at FROM users WHERE id = ?", LocalDateTime.class, userId)).isNull();
    }

    @Test
    void orderListDetailAndTimeout() throws Exception {
        String orderNo = json(createOrder("VIP_MONTHLY", "VIRTUAL")).path("data").path("orderNo").asText();

        JsonNode list = json(get("/api/v1/orders?status=PENDING", access)).path("data");
        assertThat(list.path("total").asLong()).isEqualTo(1);
        assertThat(list.path("list").get(0).path("orderNo").asText()).isEqualTo(orderNo);

        JsonNode detail = json(get("/api/v1/orders/" + orderNo, access)).path("data");
        assertThat(detail.path("status").asText()).isEqualTo("PENDING");

        jdbcTemplate.update("UPDATE orders SET pay_expire_at = ? WHERE order_no = ?",
                LocalDateTime.now().minusMinutes(1), orderNo);
        JsonNode timedOut = json(get("/api/v1/orders/" + orderNo, access)).path("data");
        assertThat(timedOut.path("status").asText()).isEqualTo("TIMEOUT");

        MvcResult other = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/api/v1/orders/" + orderNo)
                        .header("Authorization", "Bearer " + registerOther()))
                .andReturn();
        assertBiz(other, 404, 3014);
    }

    /** C-H2 / Q11-B：amount 缺失必须按金额不符拒绝，任何渠道都不得跳过金额校验。 */
    @Test
    void callbackWithoutAmountIsRejected() throws Exception {
        String orderNo = json(createOrder("VIP_MONTHLY", "VIRTUAL")).path("data").path("orderNo").asText();
        MvcResult result = callback("virtual", Map.of(
                "orderNo", orderNo, "result", "SUCCESS", "notificationId", "n-no-amount"));
        assertThat(result.getResponse().getStatus()).isEqualTo(400);
        assertThat(json(result).path("code").asInt()).isEqualTo(3017);
        assertThat(orderStatus(orderNo)).isEqualTo("PENDING");
        assertThat(callbackResult(orderNo)).isEqualTo("REJECTED");
        assertThat(vipExpire()).isNull();
    }

    /** C-M3：订单超时关闭后才到的成功回调不能静默当作重复，必须留下 REJECTED 记录供对账。 */
    @Test
    void lateSuccessCallbackAfterTimeoutIsRejectedWithTrace() throws Exception {
        String orderNo = json(createOrder("VIP_MONTHLY", "VIRTUAL")).path("data").path("orderNo").asText();
        jdbcTemplate.update("UPDATE orders SET status = 'TIMEOUT', closed_at = NOW() WHERE order_no = ?", orderNo);

        MvcResult late = callback("virtual", Map.of(
                "orderNo", orderNo, "result", "SUCCESS", "notificationId", "n-late", "amount", "19.90"));
        assertThat(late.getResponse().getStatus()).isEqualTo(200);
        assertThat(orderStatus(orderNo)).isEqualTo("TIMEOUT");
        assertThat(vipExpire()).isNull();
        String reason = jdbcTemplate.queryForObject(
                "SELECT fail_reason FROM payment_callbacks WHERE order_no = ? AND processing_result = 'REJECTED'",
                String.class, orderNo);
        assertThat(reason).contains("需人工核对");
    }

    @Test
    void disabledProviderCallbackReturns404() throws Exception {
        MvcResult result = callback("alipay", Map.of(
                "orderNo", "SL-NOT-EXIST", "result", "SUCCESS", "notificationId", "disabled-1"));
        assertThat(result.getResponse().getStatus()).isEqualTo(404);
        assertThat(json(result).path("code").asInt()).isEqualTo(2004);
    }

    private MvcResult createOrder(String planCode, String provider) throws Exception {
        return mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("planCode", planCode, "provider", provider))))
                .andReturn();
    }

    private MvcResult callback(String provider, Map<String, Object> body) throws Exception {
        return mockMvc.perform(post("/api/v1/payment/callback/" + provider)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(body)))
                .andReturn();
    }

    private String registerOther() throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", OTHER_EMAIL, "password", PASSWORD))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        return json(result).path("data").path("accessToken").asText();
    }

    private String orderStatus(String orderNo) {
        return jdbcTemplate.queryForObject("SELECT status FROM orders WHERE order_no = ?", String.class, orderNo);
    }

    private LocalDateTime vipExpire() {
        return jdbcTemplate.queryForObject(
                "SELECT vip_expire_at FROM users WHERE id = ?", LocalDateTime.class, userId);
    }

    private int callbackCount(String orderNo) {
        return jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM payment_callbacks WHERE order_no = ?", Integer.class, orderNo);
    }

    private String callbackResult(String orderNo) {
        return jdbcTemplate.queryForObject(
                "SELECT processing_result FROM payment_callbacks WHERE order_no = ? ORDER BY id DESC LIMIT 1",
                String.class, orderNo);
    }

    private MvcResult get(String url, String token) throws Exception {
        var builder = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(url);
        if (token != null) {
            builder.header("Authorization", "Bearer " + token);
        }
        return mockMvc.perform(builder).andReturn();
    }

    private void assertBiz(MvcResult result, int httpStatus, int code) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(httpStatus);
        assertThat(json(result).path("code").asInt()).isEqualTo(code);
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }

    private void clean() {
        jdbcTemplate.update("DELETE FROM payment_callbacks WHERE order_no LIKE 'SL%'");
        jdbcTemplate.update("DELETE FROM orders WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't12-%')");
        jdbcTemplate.update("DELETE FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't12-%')");
        jdbcTemplate.update("DELETE FROM user_sessions WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't12-%')");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 't12-%'");
    }
}
