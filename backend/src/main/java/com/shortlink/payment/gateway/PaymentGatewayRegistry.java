package com.shortlink.payment.gateway;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Component;

@Component
public class PaymentGatewayRegistry {

    private final Map<String, PaymentGateway> gateways = new LinkedHashMap<>();

    public PaymentGatewayRegistry(List<PaymentGateway> gatewayList) {
        for (PaymentGateway gateway : gatewayList) {
            gateways.put(gateway.provider(), gateway);
        }
    }

    public PaymentGateway get(String provider) {
        return gateways.get(provider == null ? "" : provider.toUpperCase());
    }

    public boolean enabled(String provider) {
        PaymentGateway gateway = get(provider);
        return gateway != null && gateway.enabled();
    }

    public java.util.List<PaymentGateway> enabledGateways() {
        return gateways.values().stream().filter(PaymentGateway::enabled).toList();
    }
}
