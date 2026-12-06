package com.shortlink.payment.config;

import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 支付渠道配置（Q-04）：三渠道同时注册，按 enabled 启用；下单 provider 必须是启用渠道。
 */
@Data
@ConfigurationProperties(prefix = "payment")
public class PaymentProperties {

    private Map<String, Channel> channels = new LinkedHashMap<>();

    public Channel channel(String provider) {
        return channels.get(provider == null ? "" : provider.toLowerCase());
    }

    public boolean enabled(String provider) {
        Channel channel = channel(provider);
        return channel != null && channel.isEnabled();
    }

    @Data
    public static class Channel {
        private boolean enabled;
        private String gatewayUrl;
        private String secret;
        private boolean allowInsecureCallback;
        /** C-M5：显式的渠道可用开关（取代 URL 含 "unavailable" 的魔法判断），用于演练渠道故障。 */
        private boolean available = true;
    }
}
