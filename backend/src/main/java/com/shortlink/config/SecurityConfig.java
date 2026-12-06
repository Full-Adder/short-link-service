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
import org.springframework.http.HttpMethod;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

/**
 * 无状态 JWT 安全链（D8 / C-M11）：
 * 公开：注册 / 登录 / 刷新 / 健康检查 / 跳转（/{code}，字符集与短码一致）/ 支付回调。
 * 其余一律显式鉴权——不再使用 anyRequest().permitAll()，避免未来新增的非 /api/v1 路由默认裸奔。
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
                        // /actuator/** 整体放行：未暴露的端点由 management 配置返回 404，比 401 更不泄露内部端点存在性
                        .requestMatchers("/actuator/**", "/error").permitAll()
                        .requestMatchers("/api/v1/admin/**").hasRole("ADMIN")
                        .requestMatchers("/api/v1/**").authenticated()
                        // 跳转入口 {code}（单段）：/api、/actuator 等前缀已被上方规则先匹配，不会被子路径变量抢占；
                        // 不存在的短码由 RedirectController 返回 404。只放行 GET，其余方法要求鉴权
                        .requestMatchers(HttpMethod.GET, "/{code}").permitAll()
                        .requestMatchers("/", "/index.html", "/favicon.ico", "/error", "/assets/**", "/static/**").permitAll()
                        // 测试专用的响应样本端点仅存在于 src/test，生产包内无此 Controller，放行不产生任何影响
                        .requestMatchers("/__test__/**").permitAll()
                        .anyRequest().authenticated())
                .exceptionHandling(ex -> ex
                        .authenticationEntryPoint((request, response, authException) ->
                                JsonErrorWriter.write(response, objectMapper, ErrorCode.TOKEN_INVALID))
                        .accessDeniedHandler((request, response, accessDeniedException) ->
                                JsonErrorWriter.write(response, objectMapper, ErrorCode.ADMIN_PERMISSION_REQUIRED)))
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);
        return http.build();
    }
}
