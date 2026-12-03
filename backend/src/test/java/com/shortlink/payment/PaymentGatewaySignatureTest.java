package com.shortlink.payment;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.payment.config.PaymentProperties;
import com.shortlink.payment.gateway.AlipayPaymentGateway;
import com.shortlink.payment.gateway.CallbackPayload;
import com.shortlink.payment.gateway.PaymentSignature;
import com.shortlink.payment.gateway.VirtualPaymentGateway;
import org.junit.jupiter.api.Test;

class PaymentGatewaySignatureTest {

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void signedGatewayVerifiesHmacAndRejectsTampering() {
        PaymentProperties properties = new PaymentProperties();
        PaymentProperties.Channel channel = new PaymentProperties.Channel();
        channel.setEnabled(true);
        channel.setSecret("test-secret");
        properties.getChannels().put("alipay", channel);
        AlipayPaymentGateway gateway = new AlipayPaymentGateway(properties, objectMapper);

        String canonical = PaymentSignature.canonical("SL1", "199.00", "n1", "SUCCESS");
        String signature = PaymentSignature.sign("test-secret", canonical);
        String body = "{\"orderNo\":\"SL1\",\"amount\":\"199.00\",\"notificationId\":\"n1\","
                + "\"result\":\"SUCCESS\",\"signature\":\"" + signature + "\"}";

        CallbackPayload valid = gateway.parseCallback(body);
        assertThat(valid.signatureValid()).isTrue();
        assertThat(valid.orderNo()).isEqualTo("SL1");
        assertThat(valid.amount()).isEqualByComparingTo("199.00");
        assertThat(valid.success()).isTrue();

        CallbackPayload tampered = gateway.parseCallback(body.replace("199.00", "1.00"));
        assertThat(tampered.signatureValid()).isFalse();
    }

    @Test
    void virtualGatewayOnlyAcceptsCallbackWhenDevFlagEnabled() {
        PaymentProperties properties = new PaymentProperties();
        PaymentProperties.Channel channel = new PaymentProperties.Channel();
        channel.setEnabled(true);
        channel.setAllowInsecureCallback(true);
        properties.getChannels().put("virtual", channel);
        VirtualPaymentGateway gateway = new VirtualPaymentGateway(properties, objectMapper);

        CallbackPayload valid = gateway.parseCallback(
                "{\"orderNo\":\"SL1\",\"result\":\"SUCCESS\",\"notificationId\":\"n1\"}");
        assertThat(valid.signatureValid()).isTrue();

        channel.setAllowInsecureCallback(false);
        CallbackPayload rejected = gateway.parseCallback(
                "{\"orderNo\":\"SL1\",\"result\":\"SUCCESS\",\"notificationId\":\"n1\"}");
        assertThat(rejected.signatureValid()).isFalse();
    }
}
