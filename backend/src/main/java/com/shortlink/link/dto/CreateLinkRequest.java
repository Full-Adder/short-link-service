package com.shortlink.link.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * 创建短链请求（API #9）：targetUrl 的协议与长度在服务层校验（错误码 4002）。
 */
public record CreateLinkRequest(
        @NotBlank(message = "targetUrl 不能为空")
        String targetUrl,

        String code,

        @NotBlank(message = "expiry 不能为空")
        String expiry,

        @Size(max = 50, message = "备注长度不能超过 50")
        String remark) {
}
