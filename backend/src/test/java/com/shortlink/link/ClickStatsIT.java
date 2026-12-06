package com.shortlink.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.infra.mq.ClickEvent;
import com.shortlink.infra.mq.MqNames;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T10 验收：批量消费、去重、复用 reset 过滤、跨零点归日。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ClickStatsIT {

    private static final String EMAIL = "t10-stats@short.example.com";
    private static final String PASSWORD = "Str0ngPass1";
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ObjectMapper objectMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private RabbitTemplate rabbitTemplate;

    @Autowired
    private MqNames mqNames;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Autowired
    private RabbitListenerEndpointRegistry listenerRegistry;

    @Autowired
    private RabbitAdmin rabbitAdmin;

    private String access;

    @BeforeEach
    void setUp() throws Exception {
        clean();
        MvcResult register = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", EMAIL, "password", PASSWORD))))
                .andReturn();
        assertThat(register.getResponse().getStatus()).isEqualTo(201);
        access = json(register).path("data").path("accessToken").asText();
    }

    @AfterEach
    void tearDown() {
        clean();
    }

    @Test
    void consumesOneHundredEventsAndAggregatesDaily() throws Exception {
        long linkId = createLink("https://example.com/stats");
        for (int i = 0; i < 100; i++) {
            send(new ClickEvent("t10-" + UUID.randomUUID(), codeOf(linkId), System.currentTimeMillis()));
        }

        awaitClickCount(linkId, 100);
        Long daily = jdbcTemplate.queryForObject(
                "SELECT click_count FROM link_click_daily WHERE link_id = ? AND stat_date = ?",
                Long.class, linkId, LocalDate.now(ZONE));
        assertThat(daily).isEqualTo(100);
    }

    @Test
    void deduplicatesSameEventId() throws Exception {
        long linkId = createLink("https://example.com/dedupe");
        String eventId = "t10-" + UUID.randomUUID();
        send(new ClickEvent(eventId, codeOf(linkId), System.currentTimeMillis()));
        send(new ClickEvent(eventId, codeOf(linkId), System.currentTimeMillis()));

        awaitClickCount(linkId, 1);
        Thread.sleep(800);
        assertThat(clickCount(linkId)).isEqualTo(1);
    }

    @Test
    void ignoresEventsBeforeReuseResetMark() throws Exception {
        long linkId = createLink("https://example.com/reset");
        long now = System.currentTimeMillis();
        redisTemplate.opsForValue().set("sl:click:reset:" + linkId, Long.toString(now));

        send(new ClickEvent("t10-" + UUID.randomUUID(), codeOf(linkId), now - 5000));
        send(new ClickEvent("t10-" + UUID.randomUUID(), codeOf(linkId), now + 5000));

        awaitClickCount(linkId, 1);
        Thread.sleep(800);
        assertThat(clickCount(linkId)).isEqualTo(1);
    }

    @Test
    void dailyBucketUsesEventDateNotConsumeDate() throws Exception {
        long linkId = createLink("https://example.com/cross-day");
        LocalDate yesterday = LocalDate.now(ZONE).minusDays(1);
        long clickedAt = yesterday.atTime(12, 0).atZone(ZONE).toInstant().toEpochMilli();
        send(new ClickEvent("t10-" + UUID.randomUUID(), codeOf(linkId), clickedAt));

        awaitClickCount(linkId, 1);
        Long count = jdbcTemplate.queryForObject(
                "SELECT click_count FROM link_click_daily WHERE link_id = ? AND stat_date = ?",
                Long.class, linkId, yesterday);
        assertThat(count).isEqualTo(1);
        Integer todayRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM link_click_daily WHERE link_id = ? AND stat_date = ?",
                Integer.class, linkId, LocalDate.now(ZONE));
        assertThat(todayRows).isZero();
    }

    @Test
    void poisonEventRetriesThenDeadLetters() throws Exception {
        long linkId = createLink("https://example.com/poison");
        rabbitAdmin.purgeQueue(mqNames.clickDeadLetterQueue(), false);
        String eventId = "t10-poison-" + UUID.randomUUID();
        send(new ClickEvent(eventId, codeOf(linkId), Long.MAX_VALUE));

        Object dead = rabbitTemplate.receiveAndConvert(mqNames.clickDeadLetterQueue(), 20_000);
        assertThat(dead).isInstanceOf(ClickEvent.class);
        assertThat(((ClickEvent) dead).eventId()).isEqualTo(eventId);
        assertThat(clickCount(linkId)).isZero();
    }

    /**
     * C-H6 回归：同一批次中混入毒消息，正常消息必须照常计数，而不是随整批陪葬。
     */
    @Test
    void poisonEventDoesNotTakeDownBatch() throws Exception {
        long linkId = createLink("https://example.com/batch-poison");
        rabbitAdmin.purgeQueue(mqNames.clickDeadLetterQueue(), false);
        for (int i = 0; i < 20; i++) {
            send(new ClickEvent("t10-ok-" + UUID.randomUUID(), codeOf(linkId), System.currentTimeMillis()));
        }
        send(new ClickEvent("t10-poison-" + UUID.randomUUID(), codeOf(linkId), Long.MAX_VALUE));
        for (int i = 0; i < 20; i++) {
            send(new ClickEvent("t10-ok-" + UUID.randomUUID(), codeOf(linkId), System.currentTimeMillis()));
        }

        awaitClickCount(linkId, 40);
        Thread.sleep(1500);
        assertThat(clickCount(linkId)).isEqualTo(40);
        Object dead = rabbitTemplate.receiveAndConvert(mqNames.clickDeadLetterQueue(), 10_000);
        assertThat(dead).isInstanceOf(ClickEvent.class);
        assertThat(((ClickEvent) dead).eventId()).startsWith("t10-poison-");
    }

    private void awaitListenerState(boolean running) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline) {
            boolean matched = listenerRegistry.getListenerContainers().stream()
                    .allMatch(container -> container.isRunning() == running);
            int consumers = rabbitAdmin.getQueueInfo(mqNames.clickQueue()).getConsumerCount();
            if (matched && ((running && consumers > 0) || (!running && consumers == 0))) {
                return;
            }
            Thread.sleep(50);
        }
    }

    private long createLink(String targetUrl) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("targetUrl", targetUrl, "expiry", "1M"))))
                .andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(201);
        String code = json(result).path("data").path("link").path("code").asText();
        return jdbcTemplate.queryForObject("SELECT id FROM short_links WHERE code = ?", Long.class, code);
    }

    private String codeOf(long linkId) {
        return jdbcTemplate.queryForObject("SELECT code FROM short_links WHERE id = ?", String.class, linkId);
    }

    private void send(ClickEvent event) {
        rabbitTemplate.convertAndSend(mqNames.clickExchange(), mqNames.clickRoutingKey(), event);
    }

    private long clickCount(long linkId) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT click_count FROM short_links WHERE id = ?", Long.class, linkId);
        return count == null ? 0 : count;
    }

    private void awaitClickCount(long linkId, long expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline) {
            if (clickCount(linkId) >= expected) {
                return;
            }
            Thread.sleep(100);
        }
        assertThat(clickCount(linkId)).isGreaterThanOrEqualTo(expected);
    }

    private void clean() {
        jdbcTemplate.update("DELETE FROM link_click_daily WHERE link_id IN "
                + "(SELECT id FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't10-%'))");
        jdbcTemplate.update("DELETE FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't10-%')");
        jdbcTemplate.update("DELETE FROM user_sessions WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't10-%')");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 't10-%'");
    }

    private JsonNode json(MvcResult result) throws Exception {
        return objectMapper.readTree(result.getResponse().getContentAsString());
    }
}
