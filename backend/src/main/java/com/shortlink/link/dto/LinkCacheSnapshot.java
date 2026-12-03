package com.shortlink.link.dto;

import java.time.LocalDateTime;

/**
 * 跳转缓存快照（D3）：只缓存判定所需字段，命中时零额外查询。
 */
public record LinkCacheSnapshot(
        String targetUrl,
        String status,
        LocalDateTime expiresAt,
        LocalDateTime ownerVipExpireAt,
        boolean ownerBanned) {
}
