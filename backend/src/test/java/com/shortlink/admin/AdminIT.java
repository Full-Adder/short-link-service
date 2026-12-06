package com.shortlink.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AdminIT {

    private static final String ADMIN_EMAIL = "t13-admin@short.example.com";
    private static final String USER_EMAIL = "t13-user@short.example.com";
    private static final String PASSWORD = "Str0ngPass1";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private String adminAccess;
    private String userAccess;
    private long userId;
    private String userLinkCode;

    @BeforeEach
    void setUp() throws Exception {
        clean();
        jdbcTemplate.update("INSERT INTO users (email, password_hash, role, status) VALUES (?, ?, 'ADMIN', 'ACTIVE')",
                ADMIN_EMAIL, passwordEncoder.encode(PASSWORD));
        MvcResult register = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", USER_EMAIL, "password", PASSWORD))))
                .andReturn();
        assertThat(register.getResponse().getStatus()).isEqualTo(201);
        userAccess = json(register).path("data").path("accessToken").asText();
        userId = jdbcTemplate.queryForObject("SELECT id FROM users WHERE email = ?", Long.class, USER_EMAIL);

        MvcResult adminLogin = mockMvc.perform(post("/api/v1/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", ADMIN_EMAIL, "password", PASSWORD))))
                .andReturn();
        assertThat(adminLogin.getResponse().getStatus()).isEqualTo(200);
        adminAccess = json(adminLogin).path("data").path("accessToken").asText();

        MvcResult link = mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + userAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("targetUrl", "https://example.com/admin", "expiry", "3M"))))
                .andReturn();
        assertThat(link.getResponse().getStatus()).isEqualTo(201);
        userLinkCode = json(link).path("data").path("link").path("code").asText();
    }

    @AfterEach
    void tearDown() {
        clean();
    }

    @Test
    void adminLoginAndRoleIsolation() throws Exception {
        MvcResult userOnAdmin = get("/api/v1/admin/users", userAccess);
        assertThat(userOnAdmin.getResponse().getStatus()).isEqualTo(403);
        assertThat(json(userOnAdmin).path("code").asInt()).isEqualTo(2005);

        MvcResult normalOnAdminLogin = mockMvc.perform(post("/api/v1/admin/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", USER_EMAIL, "password", PASSWORD))))
                .andReturn();
        assertThat(normalOnAdminLogin.getResponse().getStatus()).isEqualTo(403);
        assertThat(json(normalOnAdminLogin).path("code").asInt()).isEqualTo(2005);

        MvcResult users = get("/api/v1/admin/users?keyword=t13-", adminAccess);
        assertThat(users.getResponse().getStatus()).isEqualTo(200);
        assertThat(json(users).path("data").path("total").asLong()).isGreaterThanOrEqualTo(1);
    }

    @Test
    void banAndUnbanTakeEffectAndAudit() throws Exception {
        assertThat(mockMvc.perform(post("/api/v1/admin/users/" + userId + "/ban")
                        .header("Authorization", "Bearer " + adminAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "滥用"))))
                .andReturn().getResponse().getStatus()).isEqualTo(200);

        assertThat(jdbcTemplate.queryForObject("SELECT status FROM users WHERE id = ?", String.class, userId))
                .isEqualTo("BANNED");
        MvcResult afterBan = get("/api/v1/users/me", userAccess);
        assertThat(afterBan.getResponse().getStatus()).isEqualTo(401);
        assertThat(json(afterBan).path("code").asInt()).isEqualTo(2001);

        MvcResult redirect = mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get("/" + userLinkCode)).andReturn();
        assertThat(redirect.getResponse().getStatus()).isEqualTo(404);

        assertThat(mockMvc.perform(post("/api/v1/admin/users/" + userId + "/unban")
                        .header("Authorization", "Bearer " + adminAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("reason", "申诉通过"))))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(jdbcTemplate.queryForObject("SELECT status FROM users WHERE id = ?", String.class, userId))
                .isEqualTo("ACTIVE");
        assertThat(mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                        .get("/" + userLinkCode)).andReturn().getResponse().getStatus()).isEqualTo(302);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM admin_audit_logs WHERE target_user_id = ?", Integer.class, userId))
                .isEqualTo(2);
    }

    @Test
    void adjustVipOnlyExtendsAndIsAudited() throws Exception {
        String future = LocalDateTime.now().plusDays(30).withNano(0).toString();
        MvcResult adjusted = mockMvc.perform(post("/api/v1/admin/users/" + userId + "/vip")
                        .header("Authorization", "Bearer " + adminAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("expireAt", future, "reason", "补偿"))))
                .andReturn();
        assertThat(adjusted.getResponse().getStatus()).isEqualTo(200);

        String earlier = LocalDateTime.now().plusDays(1).withNano(0).toString();
        MvcResult downgrade = mockMvc.perform(post("/api/v1/admin/users/" + userId + "/vip")
                        .header("Authorization", "Bearer " + adminAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("expireAt", earlier, "reason", "降级"))))
                .andReturn();
        assertThat(downgrade.getResponse().getStatus()).isEqualTo(422);
        assertThat(json(downgrade).path("code").asInt()).isEqualTo(3019);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM admin_audit_logs WHERE action_type = 'ADJUST_VIP'", Integer.class))
                .isEqualTo(1);
    }

    /**
     * 回归（管理端调整 VIP 报「参数错误」）：管理端日期选择器提交带偏移的 ISO 8601 字符串。
     * dayjs 的 Z 输出 +08:00、ZZ 输出 +0800，两种都必须能反序列化；
     * 反序列化失败会抛 HttpMessageNotReadableException，前端只看到 4001「请求参数格式不正确」。
     */
    @Test
    void adjustVipAcceptsOffsetWithColon() throws Exception {
        assertAdjustVipAccepts("yyyy-MM-dd'T'HH:mm:ssXXX");
    }

    @Test
    void adjustVipAcceptsCompactOffsetWithoutColon() throws Exception {
        assertAdjustVipAccepts("yyyy-MM-dd'T'HH:mm:ssxx");
    }

    /**
     * 校验三种前端可能提交的形状都落到同一个服务器本地时间。
     * 无偏移的形状由 {@link #adjustVipOnlyExtendsAndIsAudited()} 覆盖。
     */
    private void assertAdjustVipAccepts(String pattern) throws Exception {
        ZoneId zone = ZoneId.of("Asia/Shanghai");
        LocalDateTime target = LocalDateTime.now(zone).plusDays(30).withNano(0);
        String payload = target.atZone(zone).format(DateTimeFormatter.ofPattern(pattern));
        MvcResult result = mockMvc.perform(post("/api/v1/admin/users/" + userId + "/vip")
                        .header("Authorization", "Bearer " + adminAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("expireAt", payload, "reason", "补偿"))))
                .andReturn();
        assertThat(result.getResponse().getStatus())
                .as("expireAt 提交格式 %s（实付 %s）必须被接受", pattern, payload)
                .isEqualTo(200);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT DATE_FORMAT(vip_expire_at, '%Y-%m-%d %H:%i:%s') FROM users WHERE id = ?",
                String.class, userId))
                .isEqualTo(target.format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
    }

    /** C-M10'：原因超长必须在参数校验层拒绝（4001），而不是落到审计 insert 时变成 500。 */
    @Test
    void overlongReasonIsRejectedByValidation() throws Exception {
        String future = LocalDateTime.now().plusDays(30).withNano(0).toString();
        String tooLong = "r".repeat(256);
        MvcResult result = mockMvc.perform(post("/api/v1/admin/users/" + userId + "/vip")
                        .header("Authorization", "Bearer " + adminAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("expireAt", future, "reason", tooLong))))
                .andReturn();
        assertBiz(result, 400, 4001);
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM admin_audit_logs WHERE target_user_id = ?", Integer.class, userId)).isZero();
    }

    @Test
    void ordersLinksOverviewAndTrend() throws Exception {
        MvcResult order = mockMvc.perform(post("/api/v1/orders")
                        .header("Authorization", "Bearer " + userAccess)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("planCode", "VIP_MONTHLY", "provider", "VIRTUAL"))))
                .andReturn();
        assertThat(order.getResponse().getStatus()).isEqualTo(201);

        JsonNode orders = json(get("/api/v1/admin/orders?userEmail=t13-user", adminAccess)).path("data");
        assertThat(orders.path("total").asLong()).isEqualTo(1);
        String orderNo = orders.path("list").get(0).path("orderNo").asText();
        JsonNode filteredOrders = json(get("/api/v1/admin/orders?orderNo=" + orderNo
                + "&status=PENDING&provider=VIRTUAL", adminAccess)).path("data");
        assertThat(filteredOrders.path("total").asLong()).isEqualTo(1);

        JsonNode links = json(get("/api/v1/admin/links?keyword=" + userLinkCode.substring(0, 3), adminAccess)).path("data");
        assertThat(links.path("total").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(json(get("/api/v1/admin/links?status=ACTIVE", adminAccess)).path("data").path("total").asLong())
                .isGreaterThanOrEqualTo(1);
        JsonNode detail = json(get("/api/v1/admin/users/" + userId, adminAccess)).path("data");
        assertThat(detail.path("user").path("email").asText()).isEqualTo(USER_EMAIL);
        assertThat(detail.path("orderCount").asLong()).isGreaterThanOrEqualTo(1);

        Long linkId = jdbcTemplate.queryForObject(
                "SELECT id FROM short_links WHERE code = ?", Long.class, userLinkCode);
        jdbcTemplate.update("INSERT INTO link_click_daily (link_id, stat_date, click_count) VALUES (?, ?, ?)",
                linkId, LocalDate.now().minusDays(1), 5);

        JsonNode trend = json(get("/api/v1/admin/links/" + linkId + "/click-trend?days=7", adminAccess)).path("data");
        assertThat(trend.path("days").asInt()).isEqualTo(7);
        assertThat(trend.path("points").size()).isEqualTo(7);
        assertThat(trend.path("total").asLong()).isEqualTo(5);
        boolean hasZero = false;
        for (JsonNode point : trend.path("points")) {
            if (point.path("count").asLong() == 0) {
                hasZero = true;
            }
        }
        assertThat(hasZero).isTrue();
        assertBiz(get("/api/v1/admin/links/" + linkId + "/click-trend?days=0", adminAccess), 400, 4001);

        JsonNode overview = json(get("/api/v1/admin/overview", adminAccess)).path("data");
        assertThat(overview.path("userCount").asLong()).isGreaterThanOrEqualTo(2);
        assertThat(overview.path("vipUserCount").asLong()).isGreaterThanOrEqualTo(0);
        assertThat(overview.path("linkCount").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(overview.path("orderCount").asLong()).isGreaterThanOrEqualTo(1);
        assertThat(overview.path("revenueThisMonth").asText()).isNotBlank();
    }

    private MvcResult get(String url, String token) throws Exception {
        return mockMvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(url)
                        .header("Authorization", "Bearer " + token))
                .andReturn();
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
                + "(SELECT id FROM users WHERE email LIKE 't13-%')");
        jdbcTemplate.update("DELETE FROM link_click_daily WHERE link_id IN "
                + "(SELECT id FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't13-%'))");
        jdbcTemplate.update("DELETE FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't13-%')");
        jdbcTemplate.update("DELETE FROM admin_audit_logs WHERE target_user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't13-%')");
        jdbcTemplate.update("DELETE FROM user_sessions WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't13-%')");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 't13-%'");
    }
}
