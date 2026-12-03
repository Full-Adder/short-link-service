package com.shortlink.payment.gateway;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.payment.config.PaymentProperties;
import com.shortlink.payment.entity.Order;
import java.math.BigDecimal;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 虚拟渠道（D-03）：仅开发期使用；allow-insecure-callback=true 时接受无签名回调。
 */
@Component
@RequiredArgsConstructor
public class VirtualPaymentGateway implements PaymentGateway {

    private final PaymentProperties properties;
    private final ObjectMapper objectMapper;

    @Override
    public String provider() {
        return "VIRTUAL";
    }

    @Override
    public boolean enabled() {
        return properties.enabled("virtual");
    }

    @Override
    public Map<String, Object> createPayParams(Order order) {
        return Map.of("mode", "virtual");
    }

    @Override
    public CallbackPayload parseCallback(String rawBody) {
        try {
            JsonNode body = objectMapper.readTree(rawBody);
            String orderNo = body.path("orderNo").asText(null);
            String result = body.path("result").asText("");
            String notificationId = body.path("notificationId").asText(null);
            BigDecimal amount = body.has("amount") ? new BigDecimal(body.path("amount").asText()) : null;
            PaymentProperties.Channel channel = properties.channel("virtual");
            boolean signatureValid = channel != null && channel.isAllowInsecureCallback();
            return new CallbackPayload(signatureValid && orderNo != null && notificationId != null,
                    orderNo, amount, notificationId, "SUCCESS".equalsIgnoreCase(result));
        } catch (Exception ex) {
            return new CallbackPayload(false, null, null, null, false);
        }
    }
}
