package com.shortlink.infra.mq;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.support.converter.Jackson2JsonMessageConverter;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 点击事件队列拓扑（D6）：主队列失败后进入死信队列人工排查。
 */
@Configuration
public class RabbitConfig {

    @Bean
    public MessageConverter rabbitMessageConverter() {
        return new Jackson2JsonMessageConverter();
    }

    @Bean
    public TopicExchange clickExchange(MqNames names) {
        return new TopicExchange(names.clickExchange(), true, false);
    }

    @Bean
    public Queue clickQueue(MqNames names) {
        return QueueBuilder.durable(names.clickQueue())
                .deadLetterExchange(names.clickDeadLetterExchange())
                .deadLetterRoutingKey(names.clickDeadLetterRoutingKey())
                .build();
    }

    @Bean
    public Binding clickBinding(@Qualifier("clickQueue") Queue clickQueue,
                                @Qualifier("clickExchange") TopicExchange clickExchange, MqNames names) {
        return BindingBuilder.bind(clickQueue).to(clickExchange).with(names.clickRoutingKey());
    }

    @Bean
    public DirectExchange clickDeadLetterExchange(MqNames names) {
        return new DirectExchange(names.clickDeadLetterExchange(), true, false);
    }

    @Bean
    public Queue clickDeadLetterQueue(MqNames names) {
        return QueueBuilder.durable(names.clickDeadLetterQueue()).build();
    }

    @Bean
    public Binding clickDeadLetterBinding(@Qualifier("clickDeadLetterQueue") Queue clickDeadLetterQueue,
                                          @Qualifier("clickDeadLetterExchange") DirectExchange clickDeadLetterExchange,
                                          MqNames names) {
        return BindingBuilder.bind(clickDeadLetterQueue).to(clickDeadLetterExchange)
                .with(names.clickDeadLetterRoutingKey());
    }
}
