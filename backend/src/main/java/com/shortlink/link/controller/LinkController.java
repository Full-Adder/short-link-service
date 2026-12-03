package com.shortlink.link.controller;

import com.shortlink.auth.security.AuthUser;
import com.shortlink.common.api.ApiResponse;
import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import com.shortlink.infra.cache.RedisKeys;
import com.shortlink.infra.ratelimit.RateLimitProperties;
import com.shortlink.infra.ratelimit.RateLimitService;
import com.shortlink.link.dto.CreateLinkRequest;
import com.shortlink.link.dto.CreateLinkResponse;
import com.shortlink.link.dto.QuotaResponse;
import com.shortlink.link.service.LinkService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 短链创建与池位（API #9、#10）。
 */
@RestController
@RequestMapping("/api/v1/links")
@RequiredArgsConstructor
public class LinkController {

    private final LinkService linkService;
    private final RateLimitService rateLimitService;
    private final RateLimitProperties rateLimitProperties;

    @PostMapping
    public ResponseEntity<ApiResponse<CreateLinkResponse>> create(
            @AuthenticationPrincipal AuthUser authUser,
            @Valid @RequestBody CreateLinkRequest request) {
        enforceCreateLimit(authUser.userId());
        CreateLinkResponse response = linkService.create(authUser.userId(), request);
        HttpStatus status = response.deduplicated() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(ApiResponse.success(response));
    }

    @GetMapping("/quota")
    public ApiResponse<QuotaResponse> quota(@AuthenticationPrincipal AuthUser authUser) {
        return ApiResponse.success(linkService.quota(authUser.userId()));
    }

    private void enforceCreateLimit(long userId) {
        RateLimitProperties.Rule rule = rateLimitProperties.getRules().get("create");
        if (rule == null) {
            return;
        }
        boolean allowed = rateLimitService.tryAcquire(
                RedisKeys.rateLimit("create", Long.toString(userId)), rule.getLimit(), rule.getWindow());
        if (!allowed) {
            throw new BizException(ErrorCode.RATE_LIMITED);
        }
    }
}
