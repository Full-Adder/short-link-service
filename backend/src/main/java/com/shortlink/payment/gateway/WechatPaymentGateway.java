package com.shortlink.payment.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.payment.config.PaymentProperties;
import org.springframework.stereotype.Component;

@Component
public class WechatPaymentGateway extends AbstractSignedGateway {

    public WechatPaymentGateway(PaymentProperties properties, ObjectMapper objectMapper) {
        super(properties, objectMapper);
    }

    @Override
    public String provider() {
        return "WECHAT";
    }

    @Override
    protected String channelKey() {
        return "wechat";
    }
}
