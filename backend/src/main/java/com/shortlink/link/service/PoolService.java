package com.shortlink.link.service;

import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import com.shortlink.link.dto.QuotaResponse;
import com.shortlink.link.entity.ShortLink;
import com.shortlink.link.mapper.ShortLinkMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

/**
 * 短码池（M03，D2）：容量判定 / 槽位复用候选 / 额度查询。
 * 创建流程必须在事务内先 lockAndCheck，再决定新建 / 复用 / 拒绝。
 */
@Service
@RequiredArgsConstructor
public class PoolService {

    public static final long FREE_CAPACITY = 100L;
    public static final long VIP_CAPACITY = 10_000L;

    private final ShortLinkMapper shortLinkMapper;
    private final Clock clock;

    public UserPool lockAndCheck(long userId) {
        Long locked = shortLinkMapper.lockUserRow(userId);
        if (locked == null) {
            throw new BizException(ErrorCode.TOKEN_INVALID);
        }
        boolean vip = isVip(userId);
        long used = shortLinkMapper.countByUser(userId);
        long capacity = vip ? VIP_CAPACITY : FREE_CAPACITY;
        return new UserPool(vip, used, capacity);
    }

    public boolean isVip(long userId) {
        LocalDateTime vipExpireAt = shortLinkMapper.selectVipExpireAt(userId);
        return vipExpireAt != null && vipExpireAt.isAfter(LocalDateTime.now(clock));
    }

    public ShortLink findReuseCandidate(long userId) {
        return shortLinkMapper.selectReusableCandidate(userId, LocalDateTime.now(clock));
    }

    public QuotaResponse quota(long userId) {
        boolean vip = isVip(userId);
        long used = shortLinkMapper.countByUser(userId);
        long restorable = shortLinkMapper.countRestorable(userId, LocalDateTime.now(clock));
        return new QuotaResponse(used, vip ? VIP_CAPACITY : FREE_CAPACITY, vip ? "VIP" : "FREE", restorable);
    }

    public record UserPool(boolean vip, long used, long capacity) {
    }
}
