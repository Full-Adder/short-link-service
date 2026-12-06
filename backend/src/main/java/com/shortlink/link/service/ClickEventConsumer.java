package com.shortlink.link.service;

import com.shortlink.infra.mq.ClickEvent;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * 点击事件消费者（D6 / C-H6）：批量接收、逐条处理。
 * 单条失败只隔离该条（投递死信）而不抛给容器——否则同一批次内已成功的消息会随整批重试，
 * 在去重缓存不可用时被重复计数。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClickEventConsumer {

    private final ClickStatsService clickStatsService;
    private final com.shortlink.infra.mq.ClickDeadLetterRecoverer deadLetterRecoverer;

    @RabbitListener(queues = "#{@mqNames.clickQueue()}", containerFactory = "batchRabbitListenerContainerFactory")
    public void onEvents(List<org.springframework.amqp.core.Message> messages) {
        for (org.springframework.amqp.core.Message message : messages) {
            ClickEvent event;
            try {
                event = (ClickEvent) deadLetterRecoverer.getMessageConverter().fromMessage(message);
            } catch (Exception ex) {
                log.warn("点击事件反序列化失败，隔离到死信: {}", ex.getMessage());
                deadLetterRecoverer.publish(message);
                continue;
            }
            try {
                clickStatsService.handle(event);
            } catch (Exception ex) {
                log.warn("点击事件处理失败，隔离到死信: eventId={}, code={}, error={}",
                        event.eventId(), event.code(), ex.getMessage());
                clickStatsService.rollbackDedupe(event.eventId());
                deadLetterRecoverer.publish(message);
            }
        }
    }
}
