package com.shortlink.link.service;

import com.shortlink.infra.mq.ClickEvent;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

/**
 * 点击事件消费者（D6）：批量接收、逐条处理；异常交给容器重试，耗尽后进死信队列。
 */
@Component
@RequiredArgsConstructor
public class ClickEventConsumer {

    private final ClickStatsService clickStatsService;

    @RabbitListener(queues = "#{@mqNames.clickQueue()}", containerFactory = "batchRabbitListenerContainerFactory")
    public void onEvents(List<ClickEvent> events) {
        for (ClickEvent event : events) {
            clickStatsService.handle(event);
        }
    }
}
