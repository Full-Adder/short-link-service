package com.shortlink.infra.mq;

import lombok.extern.slf4j.Slf4j;
import org.aopalliance.aop.Advice;
import org.springframework.amqp.core.AcknowledgeMode;
import org.springframework.amqp.rabbit.config.RetryInterceptorBuilder;
import org.springframework.amqp.rabbit.config.SimpleRabbitListenerContainerFactory;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * 批量监听容器（D6）：一次最多 50 条，逐条事务处理；
 * 失败重试 3 次后拒绝消息，由队列 DLX 转入死信队列。
 */
@Slf4j
@Configuration
public class RabbitListenerConfig {

    @Bean
    public ClickDeadLetterRecoverer clickDeadLetterRecoverer(RabbitTemplate rabbitTemplate, MqNames names) {
        return new ClickDeadLetterRecoverer(rabbitTemplate, names);
    }

    @Bean
    public SimpleRabbitListenerContainerFactory batchRabbitListenerContainerFactory(
            ConnectionFactory connectionFactory, MessageConverter rabbitMessageConverter,
            ClickDeadLetterRecoverer clickDeadLetterRecoverer) {
        SimpleRabbitListenerContainerFactory factory = new SimpleRabbitListenerContainerFactory();
        factory.setConnectionFactory(connectionFactory);
        factory.setMessageConverter(rabbitMessageConverter);
        factory.setBatchListener(true);
        factory.setConsumerBatchEnabled(true);
        factory.setBatchSize(50);
        factory.setReceiveTimeout(200L);
        factory.setAcknowledgeMode(AcknowledgeMode.AUTO);
        factory.setDefaultRequeueRejected(false);
        Advice retry = RetryInterceptorBuilder.stateless()
                .maxAttempts(3)
                .backOffOptions(200, 2.0, 2000)
                .recoverer(clickDeadLetterRecoverer)
                .build();
        factory.setAdviceChain(retry);
        return factory;
    }
}
