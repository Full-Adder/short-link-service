package com.shortlink.infra.mq;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

/**
 * T10 / C-H6 验收（死信路径）：
 * 容器级重试耗尽 → 只拒绝原消息（队列自带 x-dead-letter-exchange 会自动进 DLQ，不再重复 publish）；
 * 消费者级单条隔离 → 显式 publish 到 DLQ。
 */
class RabbitListenerConfigTest {

    private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
    private final MqNames names = new MqNames("test.");

    @Test
    void recovererRejectsWithoutDuplicatePublish() {
        ClickDeadLetterRecoverer recoverer = new RabbitListenerConfig()
                .clickDeadLetterRecoverer(rabbitTemplate, names);
        Message message = new Message("{}".getBytes(), new MessageProperties());

        assertThatThrownBy(() -> recoverer.recover(message, new RuntimeException("boom")))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        verify(rabbitTemplate, never()).send(any(), any(), any(Message.class));
    }

    @Test
    void explicitPublishRoutesToDeadLetterQueue() {
        ClickDeadLetterRecoverer recoverer = new RabbitListenerConfig()
                .clickDeadLetterRecoverer(rabbitTemplate, names);
        Message message = new Message("{}".getBytes(), new MessageProperties());

        recoverer.publish(message);

        verify(rabbitTemplate).send(eq(names.clickDeadLetterExchange()), eq(names.clickDeadLetterRoutingKey()), eq(message));
    }
}
