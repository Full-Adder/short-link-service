package com.shortlink.link.service;

import com.shortlink.link.entity.ShortLink;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * 四态派生（BR-19 / BR-20）：存储三态 + 时间 + 会员有效性。
 * 账号封禁由鉴权层拦截（封禁会递增 tokenVersion），这里不再重复判断。
 */
@Component
@RequiredArgsConstructor
public class LinkStatusResolver {

    private final Clock clock;

    public String resolve(ShortLink link, boolean ownerVip) {
        if ("DELETED".equals(link.getStatus())) {
            return "DELETED";
        }
        if ("PAUSED".equals(link.getStatus())) {
            return "PAUSED";
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (link.getExpiresAt() != null && !link.getExpiresAt().isAfter(now)) {
            return "EXPIRED";
        }
        if (link.getExpiresAt() == null && !ownerVip) {
            // 永久短链需保持 VIP；VIP 失效即暂停（BR-12）
            return "PAUSED";
        }
        return "ACTIVE";
    }
}
