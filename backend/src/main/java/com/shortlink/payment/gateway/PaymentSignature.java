package com.shortlink.payment.gateway;

import java.nio.charset.StandardCharsets;
import java.util.HexFormat;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * 沙箱仿真签名（HMAC-SHA256）：真实渠道接入时由对应 SDK 替换，业务层不变。
 */
public final class PaymentSignature {

    private PaymentSignature() {
    }

    public static String sign(String secret, String canonical) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            return HexFormat.of().formatHex(mac.doFinal(canonical.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception ex) {
            throw new IllegalStateException("HMAC 签名失败", ex);
        }
    }

    public static String canonical(String orderNo, String amount, String notificationId, String result) {
        return orderNo + "|" + amount + "|" + notificationId + "|" + result;
    }
}
