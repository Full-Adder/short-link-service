package com.shortlink.auth.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.auth.jwt.JwtService;
import com.shortlink.auth.jwt.JwtService.JwtPayload;
import com.shortlink.auth.service.TokenVersionService;
import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * access token 校验（D8）：验签 → 受众 → 过期 → tokenVersion 比对（Redis 缓存）→ 写入 SecurityContext。
 * 令牌无效返回 2001，过期返回 2002；被踢下线（版本号变化）同样 2001。
 */
@RequiredArgsConstructor
public class JwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String BEARER_PREFIX = "Bearer ";

    private final JwtService jwtService;
    private final TokenVersionService tokenVersionService;
    private final ObjectMapper objectMapper;

    private static boolean audienceAllowed(String path, String audience) {
        boolean adminToken = JwtService.ADMIN_AUDIENCE.equals(audience);
        if (adminToken) {
            // 管理端令牌只允许管理端接口与认证自助接口；不能调用户业务接口（T13 验收 1）
            return path.startsWith("/api/v1/admin/") || path.startsWith("/api/v1/auth/");
        }
        return true;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith(BEARER_PREFIX)) {
            chain.doFilter(request, response);
            return;
        }
        String token = header.substring(BEARER_PREFIX.length()).trim();
        try {
            JwtPayload payload = jwtService.parseAccessToken(token);
            if (!audienceAllowed(request.getRequestURI(), payload.audience())) {
                JsonErrorWriter.write(response, objectMapper, ErrorCode.TOKEN_INVALID);
                return;
            }
            int currentVersion = tokenVersionService.current(payload.userId());
            if (currentVersion != payload.tokenVersion()) {
                JsonErrorWriter.write(response, objectMapper, ErrorCode.TOKEN_INVALID);
                return;
            }
            AuthUser authUser = new AuthUser(payload.userId(), payload.sessionId(), payload.role());
            var authentication = new UsernamePasswordAuthenticationToken(
                    authUser, null, List.of(new SimpleGrantedAuthority("ROLE_" + payload.role())));
            SecurityContextHolder.getContext().setAuthentication(authentication);
            chain.doFilter(request, response);
        } catch (ExpiredJwtException ex) {
            JsonErrorWriter.write(response, objectMapper, ErrorCode.TOKEN_EXPIRED);
        } catch (BizException ex) {
            JsonErrorWriter.write(response, objectMapper, ex.errorCode());
        } catch (JwtException | IllegalArgumentException ex) {
            JsonErrorWriter.write(response, objectMapper, ErrorCode.TOKEN_INVALID);
        } finally {
            SecurityContextHolder.clearContext();
        }
    }
}
