package com.shortlink.link.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.shortlink.link.entity.ShortLink;
import java.time.LocalDateTime;

/**
 * 短链对象（API §4.2）。四态里的 EXPIRED 为派生值；T06 先返回存储态，T07 补四态派生。
 * canRenew / renewWindowOpensAt 的完整规则在 T08 实现（依赖有效期档位，当前表未存档位）。
 */
public record LinkVO(
        long id,
        String code,
        String shortUrl,
        String targetUrl,
        String remark,
        String status,
        LocalDateTime expiresAt,
        @JsonProperty("isPermanent") boolean isPermanent,
        long clickCount,
        int renewCount,
        int maxRenewCount,
        LocalDateTime renewWindowOpensAt,
        boolean canRenew,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {

    public static LinkVO from(ShortLink link, String shortDomain, String status,
                              LocalDateTime now, boolean ownerVip) {
        boolean permanent = link.getExpiresAt() == null;
        boolean renewableTier = "3M".equals(link.getExpiryType());
        int renewCount = link.getRenewCount() == null ? 0 : link.getRenewCount();
        LocalDateTime renewWindowOpensAt = renewableTier && link.getExpiresAt() != null
                ? link.getExpiresAt().minusDays(15) : null;
        // C-M8'：已删除的短链不可续期（走恢复），避免列表显示 canRenew=true 但接口拒绝
        boolean canRenew = renewableTier
                && !"DELETED".equals(status)
                && link.getExpiresAt() != null
                && !link.getExpiresAt().isAfter(now.plusDays(15))
                && renewCount < 2;
        return new LinkVO(
                link.getId(),
                link.getCode(),
                shortDomain + "/" + link.getCode(),
                link.getTargetUrl(),
                link.getRemark(),
                status,
                link.getExpiresAt(),
                permanent,
                link.getClickCount() == null ? 0 : link.getClickCount(),
                renewCount,
                2,
                renewWindowOpensAt,
                canRenew,
                link.getCreatedAt(),
                link.getUpdatedAt());
    }
}
