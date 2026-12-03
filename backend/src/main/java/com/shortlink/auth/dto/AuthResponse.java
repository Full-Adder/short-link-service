package com.shortlink.auth.dto;

/**
 * 注册 / 登录 / 刷新成功的统一响应（API §4.1）。
 */
public record AuthResponse(String accessToken, String refreshToken, long expiresIn, UserSummary user) {
}
