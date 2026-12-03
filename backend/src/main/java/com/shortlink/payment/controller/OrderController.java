package com.shortlink.payment.controller;

import com.shortlink.auth.security.AuthUser;
import com.shortlink.common.api.ApiResponse;
import com.shortlink.common.api.PageResponse;
import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import com.shortlink.infra.cache.RedisKeys;
import com.shortlink.infra.ratelimit.RateLimitProperties;
import com.shortlink.infra.ratelimit.RateLimitService;
import com.shortlink.payment.dto.CreateOrderRequest;
import com.shortlink.payment.dto.CreateOrderResponse;
import com.shortlink.payment.dto.OrderVO;
import com.shortlink.payment.dto.PlanVO;
import com.shortlink.payment.service.OrderService;
import com.shortlink.payment.service.PlanService;
import jakarta.validation.Valid;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class OrderController {

    private final PlanService planService;
    private final OrderService orderService;
    private final RateLimitService rateLimitService;
    private final RateLimitProperties rateLimitProperties;

    @GetMapping("/plans")
    public ApiResponse<List<PlanVO>> plans() {
        return ApiResponse.success(planService.list());
    }

    @PostMapping("/orders")
    public ResponseEntity<ApiResponse<CreateOrderResponse>> create(
            @AuthenticationPrincipal AuthUser authUser,
            @Valid @RequestBody CreateOrderRequest request) {
        enforceOrderLimit(authUser.userId());
        OrderService.CreateOrderOutcome outcome =
                orderService.create(authUser.userId(), request.planCode(), request.provider());
        HttpStatus status = outcome.existing() ? HttpStatus.OK : HttpStatus.CREATED;
        return ResponseEntity.status(status).body(ApiResponse.success(outcome.toResponse()));
    }

    @GetMapping("/orders")
    public ApiResponse<PageResponse<OrderVO>> list(@AuthenticationPrincipal AuthUser authUser,
                                                   @RequestParam(required = false) String status,
                                                   @RequestParam(defaultValue = "1") int page,
                                                   @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(orderService.list(authUser.userId(), status, page, size));
    }

    @GetMapping("/orders/{orderNo}")
    public ApiResponse<OrderVO> detail(@AuthenticationPrincipal AuthUser authUser,
                                       @PathVariable String orderNo) {
        return ApiResponse.success(orderService.detail(authUser.userId(), orderNo));
    }

    private void enforceOrderLimit(long userId) {
        RateLimitProperties.Rule rule = rateLimitProperties.getRules().get("order");
        if (rule == null) {
            return;
        }
        boolean allowed = rateLimitService.tryAcquire(
                RedisKeys.rateLimit("order", Long.toString(userId)), rule.getLimit(), rule.getWindow());
        if (!allowed) {
            throw new BizException(ErrorCode.RATE_LIMITED);
        }
    }
}
