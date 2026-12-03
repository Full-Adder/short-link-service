package com.shortlink.admin.controller;

import com.shortlink.admin.dto.AdminDtos.AdminLinkVO;
import com.shortlink.admin.dto.AdminDtos.AdminOrderVO;
import com.shortlink.admin.dto.AdminDtos.AdminReasonRequest;
import com.shortlink.admin.dto.AdminDtos.AdminUserDetailVO;
import com.shortlink.admin.dto.AdminDtos.AdminUserVO;
import com.shortlink.admin.dto.AdminDtos.AdminVipRequest;
import com.shortlink.admin.dto.AdminDtos.OverviewVO;
import com.shortlink.admin.dto.AdminDtos.TrendVO;
import com.shortlink.admin.service.AdminService;
import com.shortlink.auth.security.AuthUser;
import com.shortlink.common.api.ApiResponse;
import com.shortlink.common.api.PageResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * 管理端（API #25–#33）；鉴权由 SecurityConfig 的 ROLE_ADMIN 约束。
 */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminController {

    private final AdminService adminService;

    @GetMapping("/users")
    public ApiResponse<PageResponse<AdminUserVO>> users(@RequestParam(required = false) String keyword,
                                                       @RequestParam(required = false) String status,
                                                       @RequestParam(required = false) Boolean vip,
                                                       @RequestParam(defaultValue = "1") int page,
                                                       @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(adminService.listUsers(keyword, status, vip, page, size));
    }

    @GetMapping("/users/{id}")
    public ApiResponse<AdminUserDetailVO> userDetail(@PathVariable long id) {
        return ApiResponse.success(adminService.userDetail(id));
    }

    @PostMapping("/users/{id}/vip")
    public ApiResponse<AdminUserVO> adjustVip(@AuthenticationPrincipal AuthUser operator,
                                              @PathVariable long id,
                                              @Valid @RequestBody AdminVipRequest request) {
        return ApiResponse.success(adminService.adjustVip(
                operator.userId(), id, request.expireAt(), request.reason()));
    }

    @PostMapping("/users/{id}/ban")
    public ApiResponse<Void> ban(@AuthenticationPrincipal AuthUser operator,
                                 @PathVariable long id,
                                 @Valid @RequestBody AdminReasonRequest request) {
        adminService.ban(operator.userId(), id, request.reason());
        return ApiResponse.success(null);
    }

    @PostMapping("/users/{id}/unban")
    public ApiResponse<Void> unban(@AuthenticationPrincipal AuthUser operator,
                                   @PathVariable long id,
                                   @Valid @RequestBody AdminReasonRequest request) {
        adminService.unban(operator.userId(), id, request.reason());
        return ApiResponse.success(null);
    }

    @GetMapping("/orders")
    public ApiResponse<PageResponse<AdminOrderVO>> orders(@RequestParam(required = false) String orderNo,
                                                          @RequestParam(required = false) String userEmail,
                                                          @RequestParam(required = false) String status,
                                                          @RequestParam(required = false) String provider,
                                                          @RequestParam(defaultValue = "1") int page,
                                                          @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(adminService.listOrders(orderNo, userEmail, status, provider, page, size));
    }

    @GetMapping("/links")
    public ApiResponse<PageResponse<AdminLinkVO>> links(@RequestParam(required = false) String keyword,
                                                        @RequestParam(required = false) String status,
                                                        @RequestParam(defaultValue = "1") int page,
                                                        @RequestParam(defaultValue = "20") int size) {
        return ApiResponse.success(adminService.listLinks(keyword, status, page, size));
    }

    @GetMapping("/overview")
    public ApiResponse<OverviewVO> overview() {
        return ApiResponse.success(adminService.overview());
    }

    @GetMapping("/links/{id}/click-trend")
    public ApiResponse<TrendVO> clickTrend(@PathVariable long id,
                                           @RequestParam(defaultValue = "30") int days) {
        return ApiResponse.success(adminService.clickTrend(id, days));
    }
}
