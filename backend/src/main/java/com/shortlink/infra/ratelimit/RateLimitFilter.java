package com.shortlink.infra.ratelimit;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.auth.security.JsonErrorWriter;
import com.shortlink.common.error.ErrorCode;
import com.shortlink.infra.cache.RedisKeys;
import com.shortlink.infra.web.ClientIpResolver;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Map;
import lombok.RequiredArgsConstructor;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * 限流过滤器（D7）：在安全过滤链之前执行（先限流后鉴权），基于客户端 IP 维度（经 ClientIpResolver 解析可信代理头）。
 * 后续创建短链 / 下单 / 跳转只需追加配置规则，不改代码。
 */
@Component
@Order(Ordered.HIGHEST_PRECEDENCE + 10)
@RequiredArgsConstructor
public class RateLimitFilter extends OncePerRequestFilter {

    private final RateLimitProperties properties;
    private final RateLimitService rateLimitService;
    private final ObjectMapper objectMapper;
    private final ClientIpResolver clientIpResolver;

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        Map.Entry<String, RateLimitProperties.Rule> entry = properties.entryFor(request.getRequestURI());
        if (entry != null && "IP".equalsIgnoreCase(entry.getValue().getDimension())) {
            RateLimitProperties.Rule rule = entry.getValue();
            String key = RedisKeys.rateLimit(entry.getKey(), clientIpResolver.resolve(request));
            if (!rateLimitService.tryAcquire(key, rule.getLimit(), rule.getWindow())) {
                response.setHeader("Retry-After", Long.toString(Math.max(1, rule.getWindow().toSeconds())));
                JsonErrorWriter.write(response, objectMapper, ErrorCode.RATE_LIMITED);
                return;
            }
        }
        chain.doFilter(request, response);
    }
}
