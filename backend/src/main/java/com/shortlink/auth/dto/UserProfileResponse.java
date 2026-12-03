package com.shortlink.auth.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;

/**
 * 当前用户信息（API #5）：基础字段 + 会员派生状态 + 池位用量。
 * isVip 为服务端按到期时间计算，前端不得自行计算。
 */
public record UserProfileResponse(
        long id,
        String email,
        String nickname,
        String role,
        VipInfo vip,
        PoolInfo pool,
        LocalDateTime createdAt) {

    public record VipInfo(@JsonProperty("isVip") boolean isVip, LocalDateTime expireAt) {
    }

    public record PoolInfo(long used, long capacity, String tier, long restorableCount) {
    }
}
