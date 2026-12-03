package com.shortlink.membership.service;

import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import com.shortlink.link.service.RedirectCacheService;
import com.shortlink.membership.mapper.MembershipUserMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 会员订阅（M05 / D4 / D10）：isVip 由 vip_expire_at 派生；叠加公式 max(now, 原到期) + durationDays；
 * 两类写（支付回调 / 管理员调 VIP）统一对 users 行加锁，避免丢更新（NFR-13）。
 */
@Service
@RequiredArgsConstructor
public class MembershipService {

    private final MembershipUserMapper membershipUserMapper;
    private final RedirectCacheService redirectCacheService;
    private final Clock clock;

    public boolean isVip(long userId) {
        LocalDateTime expireAt = membershipUserMapper.selectVipExpireAt(userId);
        return expireAt != null && expireAt.isAfter(LocalDateTime.now(clock));
    }

    public LocalDateTime vipExpireAt(long userId) {
        return membershipUserMapper.selectVipExpireAt(userId);
    }

    @Transactional
    public LocalDateTime setExpireAt(long userId, LocalDateTime newExpireAt) {
        Long locked = membershipUserMapper.lockUser(userId);
        if (locked == null) {
            throw new BizException(ErrorCode.TOKEN_INVALID);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime current = membershipUserMapper.selectVipExpireAt(userId);
        LocalDateTime base = current != null && current.isAfter(now) ? current : now;
        if (newExpireAt == null || !newExpireAt.isAfter(base)) {
            throw new BizException(ErrorCode.VIP_DOWNGRADE_FORBIDDEN);
        }
        membershipUserMapper.updateVipExpireAt(userId, newExpireAt);
        redirectCacheService.invalidateByUser(userId);
        return newExpireAt;
    }

    @Transactional
    public LocalDateTime extend(long userId, int days) {
        if (days <= 0) {
            throw new BizException(ErrorCode.VALIDATION_FAILED);
        }
        Long locked = membershipUserMapper.lockUser(userId);
        if (locked == null) {
            throw new BizException(ErrorCode.TOKEN_INVALID);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDateTime current = membershipUserMapper.selectVipExpireAt(userId);
        LocalDateTime base = current != null && current.isAfter(now) ? current : now;
        LocalDateTime newExpireAt = base.plusDays(days);
        membershipUserMapper.updateVipExpireAt(userId, newExpireAt);
        redirectCacheService.invalidateByUser(userId);
        return newExpireAt;
    }
}
