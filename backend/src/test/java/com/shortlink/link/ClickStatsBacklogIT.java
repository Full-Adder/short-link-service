package com.shortlink.link;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.infra.mq.ClickEvent;
import com.shortlink.infra.mq.MqNames;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitAdmin;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.listener.RabbitListenerEndpointRegistry;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * T10 验收 5：消费者停机期间消息在队列堆积，恢复后补消费。
 * 使用独立 MQ 前缀，避免与其他测试上下文的消费者争抢同一队列。
 */
@SpringBootTest(properties = "app.mq.prefix=backlog.")
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ClickStatsBacklogIT {

    private static final String EMAIL = "t10-backlog@short.example.com";
    private static final String PASSWORD = "Str0ngPass1";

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
    private RabbitAdmin rabbitAdmin;

    @Autowired
    private RabbitListenerEndpointRegistry listenerRegistry;

    private String access;
    private long linkId;

    @BeforeEach
    void setUp() throws Exception {
        clean();
        MvcResult register = mockMvc.perform(post("/api/v1/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(Map.of("email", EMAIL, "password", PASSWORD))))
                .andReturn();
        assertThat(register.getResponse().getStatus()).isEqualTo(201);
        access = objectMapper.readTree(register.getResponse().getContentAsString())
                .path("data").path("accessToken").asText();

        MvcResult link = mockMvc.perform(post("/api/v1/links")
                        .header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectMapper.writeValueAsString(
                                Map.of("targetUrl", "https://example.com/backlog", "expiry", "1M"))))
                .andReturn();
        assertThat(link.getResponse().getStatus()).isEqualTo(201);
        String code = objectMapper.readTree(link.getResponse().getContentAsString())
                .path("data").path("link").path("code").asText();
        linkId = jdbcTemplate.queryForObject("SELECT id FROM short_links WHERE code = ?", Long.class, code);
    }

    @AfterEach
    void tearDown() {
        listenerRegistry.start();
        rabbitAdmin.purgeQueue(mqNames.clickQueue(), false);
        clean();
    }

    @Test
    void buffersWhileConsumerStoppedAndDrainsAfterRestart() throws Exception {
        listenerRegistry.stop();
        awaitConsumers(0);
        rabbitAdmin.purgeQueue(mqNames.clickQueue(), false);

        for (int i = 0; i < 5; i++) {
            rabbitTemplate.convertAndSend(mqNames.clickExchange(), mqNames.clickRoutingKey(),
                    new ClickEvent("t10-backlog-" + UUID.randomUUID(), codeOf(linkId), System.currentTimeMillis()));
        }
        Thread.sleep(800);
        assertThat(clickCount(linkId)).isZero();
        assertThat(rabbitAdmin.getQueueInfo(mqNames.clickQueue()).getMessageCount()).isGreaterThanOrEqualTo(5);

        listenerRegistry.start();
        awaitConsumers(1);
        long deadline = System.currentTimeMillis() + 15_000;
        while (System.currentTimeMillis() < deadline && clickCount(linkId) < 5) {
            Thread.sleep(100);
        }
        assertThat(clickCount(linkId)).isEqualTo(5);
    }

    private void awaitConsumers(int expected) throws InterruptedException {
        long deadline = System.currentTimeMillis() + 5_000;
        while (System.currentTimeMillis() < deadline) {
            int consumers = rabbitAdmin.getQueueInfo(mqNames.clickQueue()).getConsumerCount();
            if (consumers == expected) {
                return;
            }
            Thread.sleep(50);
        }
    }

    private String codeOf(long id) {
        return jdbcTemplate.queryForObject("SELECT code FROM short_links WHERE id = ?", String.class, id);
    }

    private long clickCount(long id) {
        Long count = jdbcTemplate.queryForObject(
                "SELECT click_count FROM short_links WHERE id = ?", Long.class, id);
        return count == null ? 0 : count;
    }

    private void clean() {
        jdbcTemplate.update("DELETE FROM link_click_daily WHERE link_id IN "
                + "(SELECT id FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't10-backlog%'))");
        jdbcTemplate.update("DELETE FROM short_links WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't10-backlog%')");
        jdbcTemplate.update("DELETE FROM user_sessions WHERE user_id IN "
                + "(SELECT id FROM users WHERE email LIKE 't10-backlog%')");
        jdbcTemplate.update("DELETE FROM users WHERE email LIKE 't10-backlog%'");
    }
}
