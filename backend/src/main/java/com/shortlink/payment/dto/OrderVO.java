package com.shortlink.payment.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.shortlink.payment.entity.Order;
import java.math.BigDecimal;
import java.time.LocalDateTime;

public record OrderVO(
        String orderNo,
        String planCode,
        String planName,
        @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount,
        String currency,
        String provider,
        String status,
        LocalDateTime payExpireAt,
        LocalDateTime paidAt,
        LocalDateTime closedAt,
        LocalDateTime createdAt) {

    public static OrderVO from(Order order) {
        return new OrderVO(order.getOrderNo(), order.getPlanCode(), order.getPlanName(), order.getAmount(),
                order.getCurrency(), order.getProvider(), order.getStatus(), order.getPayExpireAt(),
                order.getPaidAt(), order.getClosedAt(), order.getCreatedAt());
    }
}
