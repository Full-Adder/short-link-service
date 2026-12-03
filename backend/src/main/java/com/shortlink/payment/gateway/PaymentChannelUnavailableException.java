package com.shortlink.payment.gateway;

/** 渠道不可用 / 超时（T12 验收 11）：由 OrderService 映射为 5001。 */
public class PaymentChannelUnavailableException extends RuntimeException {

    public PaymentChannelUnavailableException(String message) {
        super(message);
    }
}
