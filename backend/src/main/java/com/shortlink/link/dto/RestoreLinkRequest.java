package com.shortlink.link.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 恢复短链（API #17）：必须重设目标 URL 与有效期（BR-31）。
 */
public record RestoreLinkRequest(
        @NotBlank(message = "targetUrl 不能为空") String targetUrl,
        @NotBlank(message = "expiry 不能为空") String expiry) {
}
