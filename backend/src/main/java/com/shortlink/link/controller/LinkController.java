package com.shortlink.link.controller;

import com.shortlink.auth.security.AuthUser;
import com.shortlink.common.api.ApiResponse;
import com.shortlink.common.api.PageResponse;
import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import com.shortlink.infra.cache.RedisKeys;
import com.shortlink.infra.ratelimit.RateLimitProperties;
import com.shortlink.infra.ratelimit.RateLimitService;
import com.shortlink.link.dto.CreateLinkRequest;
import com.shortlink.link.dto.CreateLinkResponse;
import com.shortlink.link.dto.LinkVO;
import com.shortlink.link.dto.QuotaResponse;
import com.shortlink.link.dto.RestorableLinkVO;
import com.shortlink.link.dto.RestoreLinkRequest;
import com.shortlink.link.dto.UpdateLinkRequest;
import com.shortlink.link.service.LinkLifecycleService;
import com.shortlink.link.service.LinkManagementService;
import com.shortlink.link.service.LinkService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 短链创建与池位（API #9、#10）。
 */
@RestController
@RequestMapping("/api/v1/links")
@RequiredArgsConstructor
public class LinkController {

    private final LinkService linkService;
    private final LinkManagementService linkManagementService;
    private final LinkLifecycleService linkLifecycleService;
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

    @GetMapping("/restorable")
    public ApiResponse<PageResponse<RestorableLinkVO>> restorable(
            @AuthenticationPrincipal AuthUser authUser,
            @RequestParam(defaultValue = "1") int page,
            @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(linkLifecycleService.restorable(authUser.userId(), page, size));
    }

    @PostMapping("/{id}/renew")
    public ApiResponse<LinkVO> renew(@AuthenticationPrincipal AuthUser authUser, @PathVariable long id) {
        return ApiResponse.success(linkLifecycleService.renew(authUser.userId(), id));
    }

    @PostMapping("/{id}/permanent")
    public ApiResponse<LinkVO> makePermanent(@AuthenticationPrincipal AuthUser authUser, @PathVariable long id) {
        return ApiResponse.success(linkLifecycleService.makePermanent(authUser.userId(), id));
    }

    @PostMapping("/{id}/restore")
    public ApiResponse<LinkVO> restore(@AuthenticationPrincipal AuthUser authUser,
                                       @PathVariable long id,
                                       @jakarta.validation.Valid @RequestBody RestoreLinkRequest request) {
        return ApiResponse.success(linkLifecycleService.restore(authUser.userId(), id, request));
    }

    @GetMapping
    public ApiResponse<PageResponse<LinkVO>> list(@AuthenticationPrincipal AuthUser authUser,
                                                  @RequestParam(defaultValue = "ACTIVE") String status,
                                                  @RequestParam(required = false) String keyword,
                                                  @RequestParam(defaultValue = "1") int page,
                                                  @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(linkManagementService.list(authUser.userId(), status, keyword, page, size));
    }

    @GetMapping("/{id}")
    public ApiResponse<LinkVO> detail(@AuthenticationPrincipal AuthUser authUser, @PathVariable long id) {
        return ApiResponse.success(linkManagementService.detail(authUser.userId(), id));
    }

    @PatchMapping("/{id}")
    public ApiResponse<LinkVO> update(@AuthenticationPrincipal AuthUser authUser,
                                      @PathVariable long id,
                                      @RequestBody UpdateLinkRequest request) {
        return ApiResponse.success(linkManagementService.update(authUser.userId(), id, request));
    }

    @DeleteMapping("/{id}")
    public ApiResponse<Void> delete(@AuthenticationPrincipal AuthUser authUser, @PathVariable long id) {
        linkManagementService.delete(authUser.userId(), id);
        return ApiResponse.success(null);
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
