package com.shortlink.payment.gateway;

import java.math.BigDecimal;

/**
 * 渠道回调解析后的统一结果（D5）。
 */
public record CallbackPayload(
        boolean signatureValid,
        String orderNo,
        BigDecimal amount,
        String notificationId,
        boolean success) {
}
