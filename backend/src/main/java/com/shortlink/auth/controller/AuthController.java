package com.shortlink.auth.controller;

import com.shortlink.auth.dto.AuthResponse;
import com.shortlink.auth.dto.LoginRequest;
import com.shortlink.auth.dto.LogoutRequest;
import com.shortlink.auth.dto.RefreshRequest;
import com.shortlink.auth.dto.RegisterRequest;
import com.shortlink.auth.security.AuthUser;
import com.shortlink.auth.service.AuthService;
import com.shortlink.common.api.ApiResponse;
import com.shortlink.infra.web.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * 认证接口（API #1–#4）。
 */
@RestController
@RequestMapping("/api/v1/auth")
@RequiredArgsConstructor
public class AuthController {

    private final AuthService authService;
    private final ClientIpResolver clientIpResolver;

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    public ApiResponse<AuthResponse> register(@Valid @RequestBody RegisterRequest request, HttpServletRequest http) {
        return ApiResponse.success(authService.register(
                request.email(), request.password(), clientIp(http), http.getHeader("User-Agent")));
    }

    @PostMapping("/login")
    public ApiResponse<AuthResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        return ApiResponse.success(authService.login(
                request.email(), request.password(), clientIp(http), http.getHeader("User-Agent")));
    }

    @PostMapping("/refresh")
    public ApiResponse<AuthResponse> refresh(@Valid @RequestBody RefreshRequest request, HttpServletRequest http) {
        return ApiResponse.success(authService.refresh(
                request.refreshToken(), clientIp(http), http.getHeader("User-Agent")));
    }

    @PostMapping("/logout")
    public ApiResponse<Void> logout(@AuthenticationPrincipal AuthUser authUser,
                                    @RequestBody(required = false) LogoutRequest request) {
        authService.logout(authUser, request == null ? null : request.refreshToken());
        return ApiResponse.success(null);
    }

    private String clientIp(HttpServletRequest request) {
        return clientIpResolver.resolve(request);
    }
}
