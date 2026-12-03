package com.shortlink.link.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import java.time.LocalDateTime;

/**
 * 可恢复短链（API #11）：在 LinkVO 基础上多一个 invalidatedAt（删除时间 / 到期时间）。
 */
public record RestorableLinkVO(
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
        LocalDateTime updatedAt,
        LocalDateTime invalidatedAt) {

    public static RestorableLinkVO from(LinkVO link, LocalDateTime invalidatedAt) {
        return new RestorableLinkVO(link.id(), link.code(), link.shortUrl(), link.targetUrl(), link.remark(),
                link.status(), link.expiresAt(), link.isPermanent(), link.clickCount(), link.renewCount(),
                link.maxRenewCount(), link.renewWindowOpensAt(), link.canRenew(), link.createdAt(),
                link.updatedAt(), invalidatedAt);
    }
}
