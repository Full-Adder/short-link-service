package com.shortlink.infra.mq;

import jakarta.annotation.PreDestroy;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.stereotype.Component;

/**
 * 点击事件异步投递（D6）：跳转线程只入有界队列，独立线程发送；
 * 队列满 / MQ 异常直接丢弃并计数，绝不影响跳转。
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ClickEventPublisher {

    private static final int QUEUE_CAPACITY = 2048;

    private final RabbitTemplate rabbitTemplate;
    private final MqNames mqNames;
    private final BlockingQueue<ClickEvent> queue = new ArrayBlockingQueue<>(QUEUE_CAPACITY);
    private final AtomicLong droppedCount = new AtomicLong();
    private final AtomicBoolean started = new AtomicBoolean(false);
    private final ExecutorService worker = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "click-event-publisher");
        thread.setDaemon(true);
        return thread;
    });

    public void publish(ClickEvent event) {
        ensureStarted();
        if (!queue.offer(event)) {
            long dropped = droppedCount.incrementAndGet();
            log.warn("点击事件队列已满，丢弃事件: code={}, dropped={}", event.code(), dropped);
        }
    }

    public long droppedCount() {
        return droppedCount.get();
    }

    private void ensureStarted() {
        if (started.compareAndSet(false, true)) {
            worker.submit(this::sendLoop);
        }
    }

    private void sendLoop() {
        while (!Thread.currentThread().isInterrupted()) {
            try {
                ClickEvent event = queue.take();
                try {
                    rabbitTemplate.convertAndSend(mqNames.clickExchange(), mqNames.clickRoutingKey(), event);
                } catch (Exception ex) {
                    long dropped = droppedCount.incrementAndGet();
                    log.warn("点击事件投递失败，丢弃: code={}, dropped={}, error={}",
                            event.code(), dropped, ex.getMessage());
                }
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                return;
            }
        }
    }

    @PreDestroy
    public void shutdown() {
        worker.shutdownNow();
    }
}
