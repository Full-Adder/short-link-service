package com.shortlink.payment.gateway;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.payment.config.PaymentProperties;
import org.springframework.stereotype.Component;

@Component
public class AlipayPaymentGateway extends AbstractSignedGateway {

    public AlipayPaymentGateway(PaymentProperties properties, ObjectMapper objectMapper) {
        super(properties, objectMapper);
    }

    @Override
    public String provider() {
        return "ALIPAY";
    }

    @Override
    protected String channelKey() {
        return "alipay";
    }
}
