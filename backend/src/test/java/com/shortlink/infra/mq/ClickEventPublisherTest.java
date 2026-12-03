package com.shortlink.infra.mq;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

import org.junit.jupiter.api.Test;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

class ClickEventPublisherTest {

    private final RabbitTemplate rabbitTemplate = mock(RabbitTemplate.class);
    private final MqNames names = new MqNames("test.");
    private final ClickEventPublisher publisher = new ClickEventPublisher(rabbitTemplate, names);

    @Test
    void sendsEventAsynchronously() {
        ClickEvent event = new ClickEvent("evt-1", "abc1234", 1L);
        publisher.publish(event);

        verify(rabbitTemplate, timeout(1500))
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
