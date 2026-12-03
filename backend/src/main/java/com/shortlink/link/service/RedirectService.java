package com.shortlink.link.service;

import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import com.shortlink.infra.cache.RedisKeys;
import com.shortlink.infra.mq.ClickEvent;
import com.shortlink.infra.mq.ClickEventPublisher;
import com.shortlink.infra.ratelimit.RateLimitProperties;
import com.shortlink.infra.ratelimit.RateLimitService;
import com.shortlink.link.dto.LinkCacheSnapshot;
import com.shortlink.link.entity.ShortLink;
import com.shortlink.link.mapper.ShortLinkMapper;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * 跳转解析（API #18 / D3）：缓存命中零额外查询；四态判定；302/410/404/429。
 * 点击事件只投递不等待（D6），失败不影响跳转（NFR-03 / NFR-05）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RedirectService {

    private final ShortLinkMapper shortLinkMapper;
    private final RedirectCacheService cacheService;
    private final ClickEventPublisher clickEventPublisher;
    private final RateLimitService rateLimitService;
    private final RateLimitProperties rateLimitProperties;
    private final Clock clock;

    public RedirectResult redirect(String code, String clientIp) {
        if (!rateLimitAllowed(clientIp)) {
            return new RedirectResult(429, null);
        }

        RedirectCacheService.CacheResult cached = cacheService.lookup(code);
        if (cached.negative()) {
            return RedirectResult.notFound();
        }
        LinkCacheSnapshot snapshot = cached.snapshot();
        if (snapshot == null) {
            snapshot = loadSnapshot(code);
            if (snapshot == null) {
                return RedirectResult.notFound();
            }
        }
        return decide(code, snapshot);
    }

    private LinkCacheSnapshot loadSnapshot(String code) {
        ShortLink link = shortLinkMapper.selectByCode(code);
        if (link == null) {
            cacheService.putNegative(code);
            return null;
        }
        String ownerStatus = shortLinkMapper.selectUserStatus(link.getUserId());
        LocalDateTime ownerVipExpireAt = shortLinkMapper.selectVipExpireAt(link.getUserId());
        LinkCacheSnapshot snapshot = new LinkCacheSnapshot(
                link.getTargetUrl(),
                link.getStatus(),
                link.getExpiresAt(),
                ownerVipExpireAt,
                "BANNED".equals(ownerStatus));
        cacheService.put(code, snapshot);
        return snapshot;
    }

    private RedirectResult decide(String code, LinkCacheSnapshot snapshot) {
        if ("DELETED".equals(snapshot.status())) {
            return RedirectResult.gone();
        }
        if ("PAUSED".equals(snapshot.status())) {
            return RedirectResult.notFound();
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (snapshot.expiresAt() != null && !snapshot.expiresAt().isAfter(now)) {
            return RedirectResult.gone();
        }
        if (snapshot.ownerBanned()) {
            return RedirectResult.notFound();
        }
        if (snapshot.expiresAt() == null
                && (snapshot.ownerVipExpireAt() == null || !snapshot.ownerVipExpireAt().isAfter(now))) {
            return RedirectResult.notFound();
        }
        clickEventPublisher.publish(new ClickEvent(
                UUID.randomUUID().toString(), code, clock.millis()));
        return RedirectResult.found(snapshot.targetUrl());
    }

    private boolean rateLimitAllowed(String clientIp) {
        RateLimitProperties.Rule rule = rateLimitProperties.getRules().get("redirect");
        if (rule == null) {
            return true;
        }
        return rateLimitService.tryAcquire(
                RedisKeys.rateLimit("redirect", clientIp), rule.getLimit(), rule.getWindow());
    }

    public record RedirectResult(int status, String location) {

        public static RedirectResult found(String location) {
            return new RedirectResult(302, location);
        }

        public static RedirectResult gone() {
            return new RedirectResult(410, null);
        }

        public static RedirectResult notFound() {
            return new RedirectResult(404, null);
        }
    }
}
