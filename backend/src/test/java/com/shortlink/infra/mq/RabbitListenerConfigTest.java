package com.shortlink.infra.mq;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;

/**
 * T10 验收（死信路径）：批量监听重试耗尽后，显式投递一份到 DLQ 并拒绝原消息。
 */
class RabbitListenerConfigTest {

    @Test
    void deadLetterRecovererPublishesToDlqAndRejectsOriginal() {
        RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
        MqNames names = new MqNames("test.");
        RabbitListenerConfig config = new RabbitListenerConfig();

        Message message = new Message("{}".getBytes(), new MessageProperties());
        MessageRecoverer recoverer = config.clickDeadLetterRecoverer(rabbitTemplate, names);

        assertThatThrownBy(() -> recoverer.recover(message, new RuntimeException("boom")))
                .isInstanceOf(AmqpRejectAndDontRequeueException.class);
        verify(rabbitTemplate).send(names.clickDeadLetterExchange(), names.clickDeadLetterRoutingKey(), message);
    }
}
