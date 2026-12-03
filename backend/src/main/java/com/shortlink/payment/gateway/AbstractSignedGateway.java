package com.shortlink.payment.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.payment.config.PaymentProperties;
import com.shortlink.payment.entity.Order;
import java.math.BigDecimal;
import java.util.Map;

/**
 * 支付宝 / 微信仿真适配器：请求组装 + HMAC 验签统一在此，真实 SDK 接入时替换签名与报文解析。
 */
public abstract class AbstractSignedGateway implements PaymentGateway {

    protected final PaymentProperties properties;
    protected final ObjectMapper objectMapper;

    protected AbstractSignedGateway(PaymentProperties properties, ObjectMapper objectMapper) {
        this.properties = properties;
        this.objectMapper = objectMapper;
    }

    protected abstract String channelKey();

    @Override
    public boolean enabled() {
        return properties.enabled(channelKey());
    }

    @Override
    public Map<String, Object> createPayParams(Order order) {
        PaymentProperties.Channel channel = properties.channel(channelKey());
        String gatewayUrl = channel == null ? "" : channel.getGatewayUrl();
        if (gatewayUrl == null || gatewayUrl.isBlank() || gatewayUrl.contains("unavailable")) {
            throw new PaymentChannelUnavailableException(channelKey() + " gateway unavailable");
        }
        return Map.of("mode", "qrcode",
                "payUrl", gatewayUrl + "?orderNo=" + order.getOrderNo() + "&amount=" + order.getAmount());
    }

    @Override
    public CallbackPayload parseCallback(String rawBody) {
        try {
            JsonNode body = objectMapper.readTree(rawBody);
            String orderNo = body.path("orderNo").asText(null);
            String amount = body.path("amount").asText("");
            String notificationId = body.path("notificationId").asText(null);
            String result = body.path("result").asText("");
            String signature = body.path("signature").asText("");
            PaymentProperties.Channel channel = properties.channel(channelKey());
            String secret = channel == null ? "" : channel.getSecret();
            String expected = PaymentSignature.sign(secret,
                    PaymentSignature.canonical(orderNo, amount, notificationId, result));
            BigDecimal amountValue = amount.isBlank() ? null : new BigDecimal(amount);
            return new CallbackPayload(expected.equalsIgnoreCase(signature), orderNo, amountValue,
                    notificationId, "SUCCESS".equalsIgnoreCase(result));
        } catch (Exception ex) {
            return new CallbackPayload(false, null, null, null, false);
        }
    }
}
