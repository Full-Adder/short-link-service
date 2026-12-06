package com.shortlink.admin.controller;

import com.shortlink.auth.dto.AuthResponse;
import com.shortlink.auth.dto.LoginRequest;
import com.shortlink.auth.service.AuthService;
import com.shortlink.common.api.ApiResponse;
import com.shortlink.infra.web.ClientIpResolver;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/auth")
@RequiredArgsConstructor
public class AdminAuthController {

    private final AuthService authService;
    private final ClientIpResolver clientIpResolver;

    @PostMapping("/login")
    public ApiResponse<AuthResponse> login(@Valid @RequestBody LoginRequest request, HttpServletRequest http) {
        return ApiResponse.success(authService.loginAdmin(
                request.email(), request.password(), clientIpResolver.resolve(http), http.getHeader("User-Agent")));
    }
}
