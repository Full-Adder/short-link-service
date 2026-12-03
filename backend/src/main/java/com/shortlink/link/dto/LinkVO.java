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

    public static LinkVO from(ShortLink link, String shortDomain) {
        return from(link, shortDomain, link.getStatus());
    }

    public static LinkVO from(ShortLink link, String shortDomain, String status) {
        boolean permanent = link.getExpiresAt() == null;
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
                link.getRenewCount() == null ? 0 : link.getRenewCount(),
                2,
                permanent ? null : link.getExpiresAt().minusDays(15),
                false,
                link.getCreatedAt(),
                link.getUpdatedAt());
    }
}
