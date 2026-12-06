package com.shortlink.link.controller;

import com.shortlink.infra.web.ClientIpResolver;
import com.shortlink.link.service.RedirectService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RestController;

/**
 * 短链跳转（API #18）：302 / 410 / 404 / 429。
 * 默认空响应体（Q-07 B，保持 API 契约）；浏览器显式 Accept: text/html 时返回极简错误页，
 * 跳转到前端 /error?state=...，避免用户看到空白页。
 */
@RestController
@RequiredArgsConstructor
public class RedirectController {

    private final RedirectService redirectService;
    private final ClientIpResolver clientIpResolver;

    @Value("${app.frontend-base-url:http://localhost:5173}")
    private String frontendBaseUrl;

    @GetMapping("/{code}")
    public ResponseEntity<Object> redirect(@PathVariable String code,
                                           @RequestHeader(value = "Accept", required = false) String accept,
                                           HttpServletRequest request) {
        RedirectService.RedirectResult result = redirectService.redirect(code, clientIpResolver.resolve(request));
        if (result.status() == 302) {
            return ResponseEntity.status(302)
                    .header(HttpHeaders.LOCATION, result.location())
                    .cacheControl(CacheControl.noStore())
                    .build();
        }
        if (acceptsHtml(accept)) {
            return ResponseEntity.status(result.status())
                    .contentType(MediaType.TEXT_HTML)
                    .cacheControl(CacheControl.noStore())
                    .body(errorPage(result.status()));
        }
        if (result.status() == 429) {
            return ResponseEntity.status(429).header(HttpHeaders.RETRY_AFTER, "1").build();
        }
        return ResponseEntity.status(result.status()).build();
    }

    private static boolean acceptsHtml(String accept) {
        return accept != null && accept.toLowerCase().contains("text/html");
    }

    private String errorPage(int status) {
        String state = switch (status) {
            case 410 -> "expired";
            case 404 -> "notfound";
            case 429 -> "ratelimit";
            default -> "notfound";
        };
        String target = frontendBaseUrl + "/error?state=" + state;
        return """
                <!doctype html>
                <html lang="zh-CN"><head><meta charset="utf-8">
                <meta name="viewport" content="width=device-width,initial-scale=1">
                <title>短链不可用</title>
                <meta http-equiv="refresh" content="0;url=%s">
                </head><body style="font-family:-apple-system,BlinkMacSystemFont,'PingFang SC',sans-serif;background:#f6f8fb;color:#16202a;display:flex;align-items:center;justify-content:center;height:100vh;margin:0">
                <div style="text-align:center">
                <h1 style="font-size:20px">短链不可用（%d）</h1>
                <p style="color:#64748b">正在前往错误页，若未自动跳转请点击 <a href="%s">这里</a>。</p>
                </div></body></html>
                """.formatted(target, status, target);
    }
}
