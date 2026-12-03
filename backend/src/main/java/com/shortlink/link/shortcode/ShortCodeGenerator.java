package com.shortlink.link.shortcode;

import java.security.SecureRandom;
import org.springframework.stereotype.Component;

/**
 * 随机短码生成器（BR-03）：默认 7 位 Base62，字符集大小写字母 + 数字。
 * 使用 SecureRandom 避免可预测序列；长度来自配置，方便后续调整。
 */
@Component
public class ShortCodeGenerator {

    private static final char[] BASE62 =
            "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz".toCharArray();

    private final SecureRandom secureRandom = new SecureRandom();
    private final int length;

    public ShortCodeGenerator(ShortCodeProperties properties) {
        int configured = properties.getRandomCodeLength();
        if (configured < 1 || configured > 20) {
            throw new IllegalStateException("shortlink.random-code-length 必须在 1–20 之间");
        }
        this.length = configured;
    }

    public String generate() {
        char[] buffer = new char[length];
        for (int i = 0; i < length; i++) {
            buffer[i] = BASE62[secureRandom.nextInt(BASE62.length)];
        }
        return new String(buffer);
    }

    public int length() {
        return length;
    }
}
