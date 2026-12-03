package com.shortlink.auth.controller;

import com.shortlink.auth.dto.ChangePasswordRequest;
import com.shortlink.auth.dto.UpdateProfileRequest;
import com.shortlink.auth.dto.UserProfileResponse;
import com.shortlink.auth.security.AuthUser;
import com.shortlink.auth.service.UserProfileService;
import com.shortlink.common.api.ApiResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 个人资料与改密（API #5–#7）。
 */
@RestController
@RequestMapping("/api/v1/users")
@RequiredArgsConstructor
public class UserController {

    private final UserProfileService userProfileService;

    @GetMapping("/me")
    public ApiResponse<UserProfileResponse> me(@AuthenticationPrincipal AuthUser authUser) {
        return ApiResponse.success(userProfileService.getProfile(authUser.userId()));
    }

    @PatchMapping("/me")
    public ApiResponse<UserProfileResponse> updateProfile(@AuthenticationPrincipal AuthUser authUser,
                                                          @Valid @RequestBody UpdateProfileRequest request) {
        return ApiResponse.success(userProfileService.updateNickname(authUser.userId(), request.nickname()));
    }

    @PutMapping("/me/password")
    public ApiResponse<Void> changePassword(@AuthenticationPrincipal AuthUser authUser,
                                            @Valid @RequestBody ChangePasswordRequest request) {
        userProfileService.changePassword(authUser.userId(), authUser.sessionId(),
                request.oldPassword(), request.newPassword());
        return ApiResponse.success(null);
    }
}
