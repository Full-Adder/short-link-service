package com.shortlink.auth.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 修改个人资料（API #6）：本期只允许改昵称，1–20 字符。
 */
public record UpdateProfileRequest(
        @NotBlank(message = "昵称不能为空")
        @Size(max = 20, message = "昵称长度不能超过 20")
        String nickname) {
}
