package com.shortlink.payment.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.shortlink.payment.entity.Order;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Map;

public record CreateOrderResponse(
        String orderNo,
        String planCode,
        String planName,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount,
        String currency,
        String provider,
        String status,
        LocalDateTime payExpireAt,
        Map<String, Object> payParams) {

    public static CreateOrderResponse from(Order order, Map<String, Object> payParams) {
        return new CreateOrderResponse(order.getOrderNo(), order.getPlanCode(), order.getPlanName(),
                order.getAmount(), order.getCurrency(), order.getProvider(), order.getStatus(),
                order.getPayExpireAt(), payParams);
    }
}
