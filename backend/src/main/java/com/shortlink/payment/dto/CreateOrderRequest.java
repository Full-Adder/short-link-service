package com.shortlink.payment.dto;

import jakarta.validation.constraints.NotBlank;

public record CreateOrderRequest(
        @NotBlank(message = "planCode 不能为空") String planCode,
        @NotBlank(message = "provider 不能为空") String provider) {
}
