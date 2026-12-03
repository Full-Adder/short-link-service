package com.shortlink.link.controller;

import com.shortlink.link.service.RedirectService;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/**
 * 短链跳转（API #18）：302 / 410 / 404 / 429；响应体为空，错误页由前端 / 网关承接。
 */
@RestController
@RequiredArgsConstructor
public class RedirectController {

    private final RedirectService redirectService;

    @GetMapping("/{code}")
    public ResponseEntity<Void> redirect(@PathVariable String code, HttpServletRequest request) {
        RedirectService.RedirectResult result = redirectService.redirect(code, request.getRemoteAddr());
        ResponseEntity.BodyBuilder builder = ResponseEntity.status(result.status());
        if (result.status() == 302) {
            builder.header(HttpHeaders.LOCATION, result.location())
                    .cacheControl(CacheControl.noStore());
        } else if (result.status() == 429) {
            builder.header(HttpHeaders.RETRY_AFTER, "1");
        }
        return builder.build();
    }
}
