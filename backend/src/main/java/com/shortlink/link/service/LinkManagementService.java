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
import com.shortlink.link.dto.UpdateLinkRequest;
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
 * 短链列表 / 详情 / 修改 / 逻辑删除（API #8、#12、#13、#14）。
 * 四态派生与过滤映射严格按 API §4.2；写操作后清理跳转缓存。
 */
@Service
@RequiredArgsConstructor
public class LinkManagementService {

    private static final Set<String> STATUSES = Set.of("ACTIVE", "PAUSED", "EXPIRED", "DELETED");

    private final ShortLinkMapper shortLinkMapper;
    private final LinkStatusResolver statusResolver;
    private final TargetUrlValidator targetUrlValidator;
    private final LinkCacheService linkCacheService;
    private final PoolService poolService;
    private final Clock clock;

    @Value("${app.short-domain:http://localhost:8080}")
    private String shortDomain;

    public PageResponse<LinkVO> list(long userId, String status, String keyword, int page, int size) {
        String filter = status == null || status.isBlank()
                ? "ACTIVE" : status.trim().toUpperCase(Locale.ROOT);
        if (!STATUSES.contains(filter)) {
            throw validation("status", "状态必须为 ACTIVE / PAUSED / EXPIRED / DELETED");
        }
        if (page < 1) {
            throw validation("page", "页码从 1 开始");
        }
        if (size < 1 || size > 100) {
            throw validation("size", "每页条数需在 1–100 之间");
        }
        boolean vip = poolService.isVip(userId);
        LocalDateTime now = LocalDateTime.now(clock);

        QueryWrapper<ShortLink> wrapper = new QueryWrapper<>();
        wrapper.eq("user_id", userId);
        switch (filter) {
            case "ACTIVE" -> {
                wrapper.eq("status", "ACTIVE");
                if (vip) {
                    wrapper.and(w -> w.gt("expires_at", now).or().isNull("expires_at"));
                } else {
                    wrapper.gt("expires_at", now);
                }
            }
            case "PAUSED" -> {
                if (vip) {
                    wrapper.eq("status", "PAUSED");
                } else {
                    wrapper.and(w -> w.eq("status", "PAUSED")
                            .or(x -> x.eq("status", "ACTIVE").isNull("expires_at")));
                }
            }
            case "EXPIRED" -> wrapper.eq("status", "ACTIVE")
                    .isNotNull("expires_at").le("expires_at", now);
            case "DELETED" -> wrapper.eq("status", "DELETED");
            default -> throw validation("status", "非法状态");
        }
        if (keyword != null && !keyword.isBlank()) {
            String escaped = escapeLike(keyword.trim());
            wrapper.and(w -> w.likeRight("code", escaped).or().likeRight("target_url", escaped));
        }
        wrapper.orderByDesc("created_at");

        Page<ShortLink> result = shortLinkMapper.selectPage(new Page<>(page, size), wrapper);
        List<LinkVO> list = result.getRecords().stream()
                .map(link -> LinkVO.from(link, shortDomain, statusResolver.resolve(link, vip), now, vip))
                .toList();
        return PageResponse.of(result.getCurrent(), result.getSize(), result.getTotal(), list);
    }

    public LinkVO detail(long userId, long linkId) {
        ShortLink link = findOwned(userId, linkId);
        boolean vip = poolService.isVip(userId);
        String status = statusResolver.resolve(link, vip);
        if ("EXPIRED".equals(status)) {
            throw new BizException(ErrorCode.LINK_EXPIRED);
        }
        if ("DELETED".equals(status)) {
            throw new BizException(ErrorCode.LINK_DELETED);
        }
        return LinkVO.from(link, shortDomain, status, LocalDateTime.now(clock), vip);
    }

    @Transactional
    public LinkVO update(long userId, long linkId, UpdateLinkRequest request) {
        if (request.hasForbiddenField()) {
            throw validation("code", "短码与有效期不允许直接修改（BR-07 / BR-54）");
        }
        if (request.isEmpty()) {
            throw validation("request", "至少提供一个可修改字段");
        }
        ShortLink link = findOwned(userId, linkId);
        boolean vip = poolService.isVip(userId);
        if ("DELETED".equals(statusResolver.resolve(link, vip))) {
            throw new BizException(ErrorCode.LINK_STATE_CONFLICT);
        }

        LambdaUpdateWrapper<ShortLink> update = new LambdaUpdateWrapper<ShortLink>()
                .eq(ShortLink::getId, linkId);
        if (request.getTargetUrl() != null) {
            update.set(ShortLink::getTargetUrl, targetUrlValidator.validate(request.getTargetUrl()));
        }
        if (request.getRemark() != null) {
            if (request.getRemark().length() > 50) {
                throw validation("remark", "备注长度不能超过 50");
            }
            update.set(ShortLink::getRemark, request.getRemark());
        }
        if (request.getEnabled() != null) {
            update.set(ShortLink::getStatus, request.getEnabled() ? "ACTIVE" : "PAUSED");
        }
        shortLinkMapper.update(null, update);

        ShortLink updated = shortLinkMapper.selectById(linkId);
        linkCacheService.invalidate(userId, updated.getCode());
        return LinkVO.from(updated, shortDomain, statusResolver.resolve(updated, vip),
                LocalDateTime.now(clock), vip);
    }

    @Transactional
    public void delete(long userId, long linkId) {
        ShortLink link = findOwned(userId, linkId);
        boolean vip = poolService.isVip(userId);
        if ("DELETED".equals(statusResolver.resolve(link, vip))) {
            throw new BizException(ErrorCode.LINK_STATE_CONFLICT);
        }
        shortLinkMapper.update(null, new LambdaUpdateWrapper<ShortLink>()
                .eq(ShortLink::getId, linkId)
                .set(ShortLink::getStatus, "DELETED")
                .set(ShortLink::getDeletedAt, LocalDateTime.now(clock)));
        linkCacheService.invalidate(userId, link.getCode());
    }

    private ShortLink findOwned(long userId, long linkId) {
        ShortLink link = shortLinkMapper.selectOne(new QueryWrapper<ShortLink>()
                .eq("id", linkId).eq("user_id", userId));
        if (link == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return link;
    }

    private static String escapeLike(String value) {
        return value.replace("\\", "\\\\")
                .replace("%", "\\%")
                .replace("_", "\\_");
    }

    private static BizException validation(String field, String message) {
        return new BizException(ErrorCode.VALIDATION_FAILED, "参数校验失败",
                new ValidationErrorData(List.of(new FieldErrorItem(field, message))));
    }
}
