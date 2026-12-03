package com.shortlink.auth;

import com.shortlink.auth.jwt.JwtProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

/**
 * 账号模块基础配置：密码哈希器（BCrypt，强度因子 10）。
 * 完整 Spring Security 过滤链在 T03 接入。
 */
@Configuration
@EnableConfigurationProperties({AdminAccountProperties.class, JwtProperties.class})
public class AuthConfig {

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }
}
