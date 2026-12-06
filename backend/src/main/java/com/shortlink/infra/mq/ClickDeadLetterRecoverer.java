package com.shortlink.infra.mq;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.retry.MessageBatchRecoverer;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import org.springframework.amqp.support.converter.MessageConverter;

/**
 * 死信投递（T10 / D6 / C-H6）。
 * 消费者侧对单条失败消息显式投递到 DLQ（批量容器下整批 reject 会连累同批其他消息）。
 * recoverer 入口仍保留给容器级重试耗尽的场景：此时队列已配置 x-dead-letter-exchange，
 * reject 即可自动进入 DLQ，不再重复 publish（否则 DLQ 会收到两份）。
 */
@Slf4j
@RequiredArgsConstructor
public class ClickDeadLetterRecoverer implements MessageRecoverer, MessageBatchRecoverer {

    private final RabbitTemplate rabbitTemplate;
    private final MqNames names;

    public MessageConverter getMessageConverter() {
        return rabbitTemplate.getMessageConverter();
    }

    @Override
    public void recover(Message message, Throwable cause) {
        throw new AmqpRejectAndDontRequeueException("click event dead-lettered", cause);
    }

    @Override
    public void recover(java.util.List<Message> messages, Throwable cause) {
        throw new AmqpRejectAndDontRequeueException("click events dead-lettered", cause);
    }

    /** 消费者主动隔离单条消息时调用。 */
    public void publish(Message message) {
        try {
            rabbitTemplate.send(names.clickDeadLetterExchange(), names.clickDeadLetterRoutingKey(), message);
            log.warn("点击事件已隔离到死信队列");
        } catch (Exception ex) {
            log.error("死信投递失败，消息丢失", ex);
        }
    }
}
