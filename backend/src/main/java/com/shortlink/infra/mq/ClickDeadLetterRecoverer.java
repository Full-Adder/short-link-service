package com.shortlink.infra.mq;

import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.AmqpRejectAndDontRequeueException;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.retry.MessageBatchRecoverer;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;

/**
 * 批量监听重试耗尽恢复器（T10 / D6）：
 * 批量容器只会在 recoverer 实现 MessageBatchRecoverer 时调用批量回调，
 * 因此显式逐条投递到 DLQ 后再拒绝原消息，避免 Spring AMQP 默认 recoverer 静默 ACK 丢弃。
 */
@Slf4j
@RequiredArgsConstructor
public class ClickDeadLetterRecoverer implements MessageRecoverer, MessageBatchRecoverer {

    private final RabbitTemplate rabbitTemplate;
    private final MqNames names;

    @Override
    public void recover(Message message, Throwable cause) {
        publish(message);
        throw new AmqpRejectAndDontRequeueException("click event dead-lettered", cause);
    }

    @Override
    public void recover(List<Message> messages, Throwable cause) {
        messages.forEach(this::publish);
        throw new AmqpRejectAndDontRequeueException("click events dead-lettered", cause);
    }

    private void publish(Message message) {
        try {
            rabbitTemplate.send(names.clickDeadLetterExchange(), names.clickDeadLetterRoutingKey(), message);
            log.warn("点击事件重试耗尽，已投递死信队列");
        } catch (Exception ex) {
            log.error("显式死信投递失败", ex);
        }
    }
}
