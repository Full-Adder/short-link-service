package com.shortlink.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.auth.jwt.JwtService;
import com.shortlink.auth.security.JwtAuthenticationFilter;
import com.shortlink.auth.security.JsonErrorWriter;
import com.shortlink.auth.service.TokenVersionService;
import com.shortlink.common.error.ErrorCode;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * 无状态 JWT 安全链（D8）：
 * 公开：注册 / 登录 / 刷新 / 健康检查；用户接口需 access token。
 * 认证失败返回统一响应体（2001），权限不足 2005。
 */
@Configuration
@EnableWebSecurity
public class SecurityConfig {

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http,
                                                   JwtService jwtService,
                                                   TokenVersionService tokenVersionService,
                                                   ObjectMapper objectMapper) throws Exception {
        JwtAuthenticationFilter jwtFilter =
                new JwtAuthenticationFilter(jwtService, tokenVersionService, objectMapper);
        http.csrf(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .authorizeHttpRequests(auth -> auth
                        .requestMatchers("/api/v1/auth/register", "/api/v1/auth/login", "/api/v1/auth/refresh")
                        .permitAll()
                        .requestMatchers("/api/v1/plans", "/api/v1/payment/channels",
                                "/api/v1/payment/callback/**", "/api/v1/admin/auth/login").permitAll()
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/error").permitAll()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/**").authenticated()
                        .anyRequest().permitAll())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) ->
                                JsonErrorWriter.write(response, objectMapper, ErrorCode.TOKEN_INVALID))
                        .accessDeniedHandler((request, response, accessDeniedException) ->
                                JsonErrorWriter.write(response, objectMapper, ErrorCode.ADMIN_PERMISSION_REQUIRED)))
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
