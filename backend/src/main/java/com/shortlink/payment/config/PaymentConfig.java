package com.shortlink.payment.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;
import org.springframework.util.StringUtils;

/**
 * 支付配置启动校验（C-H3 / C-M6）：
 * 1) prod profile 下禁止启用虚拟渠道与免验签回调，否则应用拒绝启动——
 *    该开关一旦误配，任何人知道订单号即可零成本开通 VIP。
 * 2) 已启用渠道的密钥不得为空、不得是仓库内公开的 dev 占位值。
 */
@Slf4j
@Configuration
@RequiredArgsConstructor
@EnableConfigurationProperties(PaymentProperties.class)
public class PaymentConfig {

    static final String PROD_PROFILE = "prod";

    private final PaymentProperties properties;
    private final Environment environment;

    @PostConstruct
    void validateOnStartup() {
        boolean prod = environment.matchesProfiles(PROD_PROFILE);
        PaymentProperties.Channel virtual = properties.channel("virtual");
        if (prod && virtual != null && (virtual.isEnabled() || virtual.isAllowInsecureCallback())) {
            throw new IllegalStateException(
                    "生产环境禁止启用虚拟支付渠道 / 免验签回调，请检查 payment.channels.virtual.* 配置");
        }
        for (java.util.Map.Entry<String, PaymentProperties.Channel> entry : properties.getChannels().entrySet()) {
            PaymentProperties.Channel channel = entry.getValue();
            if (!channel.isEnabled() || "virtual".equals(entry.getKey())) {
                continue;
            }
            if (!StringUtils.hasText(channel.getSecret()) || channel.getSecret().startsWith("dev-")) {
                throw new IllegalStateException(
                        "支付渠道 " + entry.getKey() + " 已启用但密钥为空或为开发占位值，请通过环境变量注入");
            }
        }
        log.info("支付渠道就绪: enabled={}", properties.getChannels().entrySet().stream()
                .filter(e -> e.getValue().isEnabled()).map(java.util.Map.Entry::getKey).toList());
    }
}
