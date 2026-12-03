package com.shortlink.auth.security;

/**
 * 认证后的当前用户（从 access token 解析，不再查库）。
 */
public record AuthUser(long userId, long sessionId, String role) {
}
