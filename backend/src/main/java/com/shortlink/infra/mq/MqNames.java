package com.shortlink.infra.mq;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * MQ 名称（D6 / D-04）：测试环境加 test. 前缀，避免与开发环境串消息。
 */
@Component
public class MqNames {

    private final String prefix;

    public MqNames(@Value("${app.mq.prefix:}") String prefix) {
        this.prefix = prefix == null ? "" : prefix;
    }

    public String clickExchange() {
        return prefix + "shortlink.click.exchange";
    }

    public String clickQueue() {
        return prefix + "shortlink.click.queue";
    }

    public String clickRoutingKey() {
        return "click";
    }

    public String clickDeadLetterExchange() {
        return prefix + "shortlink.click.dlx";
    }

    public String clickDeadLetterQueue() {
        return prefix + "shortlink.click.dlq";
    }

    public String clickDeadLetterRoutingKey() {
        return "dead";
    }
}
