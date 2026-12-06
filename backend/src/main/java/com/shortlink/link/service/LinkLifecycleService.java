package com.shortlink.link.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.shortlink.common.api.PageResponse;
import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import com.shortlink.common.error.GlobalExceptionHandler.FieldErrorItem;
import com.shortlink.common.error.GlobalExceptionHandler.ValidationErrorData;
import com.shortlink.link.dto.LinkVO;
import com.shortlink.link.dto.RestorableLinkVO;
import com.shortlink.link.dto.RestoreLinkRequest;
import com.shortlink.link.entity.ShortLink;
import com.shortlink.link.mapper.ShortLinkMapper;
import com.shortlink.link.validation.TargetUrlValidator;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 续期 / 转永久 / 恢复 / 可恢复列表（API #11、#15–#17）。
 * 续期仅 3 月档；已过期 3 月档随时可续；每次 +3 月；Q-11 定 B：所有用户最多 2 次（与 LinkVO.maxRenewCount 一致）。
 * 恢复重设目标与有效期，池位不变；Q-06 定 A：恢复后 renew_count 归零。
 */
@Service
@RequiredArgsConstructor
public class LinkLifecycleService {

    private static final Set<String> ALLOWED_EXPIRIES = Set.of("7D", "1M", "3M", "PERMANENT");
    private static final int MAX_RENEW_COUNT = 2;

    private final ShortLinkMapper shortLinkMapper;
    private final LinkStatusResolver statusResolver;
    private final TargetUrlValidator targetUrlValidator;
    private final LinkCacheService linkCacheService;
    private final PoolService poolService;
    private final Clock clock;

    @Value("${app.short-domain:http://localhost:8080}")
    private String shortDomain;

    public PageResponse<RestorableLinkVO> restorable(long userId, int page, int size) {
        if (page < 1) {
            throw validation("page", "页码从 1 开始");
        }
        if (size < 1 || size > 100) {
            throw validation("size", "每页条数需在 1–100 之间");
        }
        boolean vip = poolService.isVip(userId);
        LocalDateTime now = LocalDateTime.now(clock);
        QueryWrapper<ShortLink> wrapper = new QueryWrapper<ShortLink>()
                .eq("user_id", userId)
                .and(w -> w.eq("status", "DELETED")
                        .or(x -> x.eq("status", "ACTIVE").isNotNull("expires_at").le("expires_at", now)))
                .orderByDesc("created_at");
        Page<ShortLink> result = shortLinkMapper.selectPage(new Page<>(page, size), wrapper);
        List<RestorableLinkVO> list = result.getRecords().stream().map(link -> {
            LinkVO vo = LinkVO.from(link, shortDomain, statusResolver.resolve(link, vip), now, vip);
            LocalDateTime invalidatedAt = link.getDeletedAt() != null ? link.getDeletedAt() : link.getExpiresAt();
            return RestorableLinkVO.from(vo, invalidatedAt);
        }).toList();
        return PageResponse.of(result.getCurrent(), result.getSize(), result.getTotal(), list);
    }

    @Transactional
    public LinkVO renew(long userId, long linkId) {
        // 行锁内读取，避免并发续期用旧的 expires_at 覆盖对方结果（C-M4）
        ShortLink link = findOwnedForUpdate(userId, linkId);
        boolean vip = poolService.isVip(userId);
        String status = statusResolver.resolve(link, vip);
        if ("DELETED".equals(status)) {
            throw new BizException(ErrorCode.LINK_STATE_CONFLICT);
        }
        if (link.getExpiresAt() == null || !"3M".equals(link.getExpiryType())) {
            throw new BizException(ErrorCode.RENEW_NOT_SUPPORTED);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        if (link.getExpiresAt().isAfter(now.plusDays(15))) {
            throw new BizException(ErrorCode.RENEW_WINDOW_CLOSED);
        }
        int renewCount = link.getRenewCount() == null ? 0 : link.getRenewCount();
        if (renewCount >= MAX_RENEW_COUNT) {
            throw new BizException(ErrorCode.RENEW_LIMIT_REACHED);
        }
        LocalDateTime base = link.getExpiresAt().isBefore(now) ? now : link.getExpiresAt();
        LocalDateTime newExpiresAt = base.plusMonths(3);
        // C-M4：条件更新避免并发续期「各 +1 但只算一次」；以数据库当前值作为计数基准
        int updatedRows = shortLinkMapper.update(null, new LambdaUpdateWrapper<ShortLink>()
                .eq(ShortLink::getId, linkId)
                .lt(ShortLink::getRenewCount, MAX_RENEW_COUNT)
                .set(ShortLink::getExpiresAt, newExpiresAt)
                .setSql("renew_count = renew_count + 1"));
        if (updatedRows == 0) {
            throw new BizException(ErrorCode.RENEW_LIMIT_REACHED);
        }
        linkCacheService.invalidate(userId, link.getCode());
        ShortLink updated = shortLinkMapper.selectById(linkId);
        return LinkVO.from(updated, shortDomain, statusResolver.resolve(updated, vip), now, vip);
    }

    @Transactional
    public LinkVO makePermanent(long userId, long linkId) {
        ShortLink link = findOwned(userId, linkId);
        boolean vip = poolService.isVip(userId);
        if (!vip) {
            throw new BizException(ErrorCode.PERMANENT_VIP_ONLY);
        }
        if (!"RANDOM".equals(link.getCodeType())) {
            throw new BizException(ErrorCode.PERMANENT_RANDOM_ONLY);
        }
        if ("DELETED".equals(statusResolver.resolve(link, vip))) {
            throw new BizException(ErrorCode.LINK_STATE_CONFLICT);
        }
        shortLinkMapper.update(null, new LambdaUpdateWrapper<ShortLink>()
                .eq(ShortLink::getId, linkId)
                .set(ShortLink::getExpiresAt, null)
                .set(ShortLink::getExpiryType, "PERMANENT")
                .set(ShortLink::getRenewCount, 0)
                .set(ShortLink::getStatus, "ACTIVE"));
        linkCacheService.invalidate(userId, link.getCode());
        ShortLink updated = shortLinkMapper.selectById(linkId);
        return LinkVO.from(updated, shortDomain, statusResolver.resolve(updated, vip),
                LocalDateTime.now(clock), vip);
    }

    @Transactional
    public LinkVO restore(long userId, long linkId, RestoreLinkRequest request) {
        ShortLink link = findOwned(userId, linkId);
        boolean vip = poolService.isVip(userId);
        String status = statusResolver.resolve(link, vip);
        if (!"EXPIRED".equals(status) && !"DELETED".equals(status)) {
            throw new BizException(ErrorCode.LINK_STATE_CONFLICT);
        }
        String targetUrl = targetUrlValidator.validate(request.targetUrl());
        String expiry = normalizeExpiry(request.expiry());
        if ("PERMANENT".equals(expiry) && !vip) {
            throw new BizException(ErrorCode.PERMANENT_VIP_ONLY);
        }
        LocalDateTime expiresAt = resolveExpiresAt(expiry);
        shortLinkMapper.update(null, new LambdaUpdateWrapper<ShortLink>()
                .eq(ShortLink::getId, linkId)
                .set(ShortLink::getTargetUrl, targetUrl)
                .set(ShortLink::getExpiresAt, expiresAt)
                .set(ShortLink::getExpiryType, expiry)
                .set(ShortLink::getStatus, "ACTIVE")
                .set(ShortLink::getDeletedAt, null)
                .set(ShortLink::getRenewCount, 0));
        linkCacheService.invalidate(userId, link.getCode());
        ShortLink updated = shortLinkMapper.selectById(linkId);
        return LinkVO.from(updated, shortDomain, statusResolver.resolve(updated, vip),
                LocalDateTime.now(clock), vip);
    }

    private ShortLink findOwnedForUpdate(long userId, long linkId) {
        ShortLink link = shortLinkMapper.selectByIdForUpdate(linkId);
        if (link == null || !link.getUserId().equals(userId)) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return link;
    }

    private ShortLink findOwned(long userId, long linkId) {
        ShortLink link = shortLinkMapper.selectOne(new QueryWrapper<ShortLink>()
                .eq("id", linkId).eq("user_id", userId));
        if (link == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return link;
    }

    private static String normalizeExpiry(String rawExpiry) {
        String expiry = rawExpiry == null ? "" : rawExpiry.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_EXPIRIES.contains(expiry)) {
            throw validationStatic("expiry", "有效期档位必须为 7D / 1M / 3M / PERMANENT");
        }
        return expiry;
    }

    private LocalDateTime resolveExpiresAt(String expiry) {
        LocalDateTime now = LocalDateTime.now(clock);
        return switch (expiry) {
            case "7D" -> now.plusDays(7);
            case "1M" -> now.plusMonths(1);
            case "3M" -> now.plusMonths(3);
            case "PERMANENT" -> null;
            default -> throw validation("expiry", "非法有效期档位");
        };
    }

    private static BizException validationStatic(String field, String message) {
        return validation(field, message);
    }

    private static BizException validation(String field, String message) {
        return new BizException(ErrorCode.VALIDATION_FAILED, "参数校验失败",
                new ValidationErrorData(List.of(new FieldErrorItem(field, message))));
    }
}
