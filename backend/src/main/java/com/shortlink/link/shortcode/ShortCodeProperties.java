package com.shortlink.link.shortcode;

import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 短码配置（BR-03 / BR-05 / API §1.6）：
 * random-code-length 可配置（本期 7）；reserved-codes 由 application.yml 维护，新增单段路由必须同步追加。
 */
@ConfigurationProperties(prefix = "shortlink")
public class ShortCodeProperties {

    private int randomCodeLength = 7;
    private List<String> reservedCodes = new ArrayList<>();

    public int getRandomCodeLength() {
        return randomCodeLength;
    }

    public void setRandomCodeLength(int randomCodeLength) {
        this.randomCodeLength = randomCodeLength;
    }

    public List<String> getReservedCodes() {
        return reservedCodes;
    }

    public void setReservedCodes(List<String> reservedCodes) {
        this.reservedCodes = reservedCodes;
    }
}
