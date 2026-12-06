package com.shortlink.infra.mq;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

class ClickEventPublisherTest {

    private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
    private final MqNames names = new MqNames("test.");
    private final ClickEventPublisher publisher = new ClickEventPublisher(rabbitTemplate, names);

    /**
     * 投递发生在独立线程池，用 CountDownLatch 等待「已投递」这一事实，
     * 而不是轮询 mock 交互——全量测试同时启动多个 Spring 上下文时，
     * 固定 1.5s 的 Mockito timeout 会因 CPU 争抢而偶发失败。
     */
    @Test
    void sendsEventAsynchronously() throws InterruptedException {
        ClickEvent event = new ClickEvent("evt-1", "abc1234", 1L);
        CountDownLatch delivered = new CountDownLatch(1);
        doAnswer(invocation -> {
            delivered.countDown();
            return null;
        }).when(rabbitTemplate).convertAndSend(anyString(), anyString(), any(Object.class));

        publisher.publish(event);

        assertThat(delivered.await(5, TimeUnit.SECONDS))
                .as("点击事件应被异步投递到 MQ")
                .isTrue();
        verify(rabbitTemplate)
                .convertAndSend(eq("test.shortlink.click.exchange"), eq("click"), eq(event));
        publisher.shutdown();
    }

    @Test
    void doesNotThrowWhenMqFails() {
        doThrow(new IllegalStateException("mq down"))
                .when(rabbitTemplate).convertAndSend(any(String.class), any(String.class), any(Object.class));

        assertThatCode(() -> publisher.publish(new ClickEvent("evt-2", "abc1234", 1L)))
                .doesNotThrowAnyException();
        publisher.shutdown();
    }
}
