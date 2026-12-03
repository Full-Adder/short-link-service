package com.shortlink.auth.dto;

/**
 * 登出请求：refreshToken 可选，不传则吊销当前 access token 绑定的会话。
 */
public record LogoutRequest(String refreshToken) {
}
