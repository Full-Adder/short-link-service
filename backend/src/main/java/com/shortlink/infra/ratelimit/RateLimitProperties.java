package com.shortlink.infra.ratelimit;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 限流规则（D7 / D-08）：按「规则名 → 路径 / 阈值 / 窗口」配置，代码不写死。
 */
@Data
@ConfigurationProperties(prefix = "sl.rate-limit")
public class RateLimitProperties {

    private Map<String, Rule> rules = new LinkedHashMap<>();

    /** 返回匹配该请求路径的规则；未配置则不限流。 */
    public Map.Entry<String, Rule> entryFor(String path) {
        for (Map.Entry<String, Rule> entry : rules.entrySet()) {
            if (path.equals(entry.getValue().getPath())) {
                return entry;
            }
        }
        return null;
    }

    @Data
    public static class Rule {
        private String path;
        private int limit;
        private Duration window;
        /** 维度：IP（过滤器）或 USER（业务层，如创建 / 下单）。 */
        private String dimension = "IP";
    }
}
