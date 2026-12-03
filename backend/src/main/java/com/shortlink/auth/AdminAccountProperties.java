package com.shortlink.auth;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * 预置管理员配置（ACC-06 / BR-37 / D-02）。
 * 邮箱与口令只从环境变量或配置文件注入，不落库、不进代码。
 */
@ConfigurationProperties(prefix = "app.admin")
public record AdminAccountProperties(String email, String password) {
}
