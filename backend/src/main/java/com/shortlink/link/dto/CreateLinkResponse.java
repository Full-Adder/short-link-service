package com.shortlink.link.dto;

/**
 * 创建短链响应（API #9）：reused / reusedCode / notice 只在池满复用时出现。
 */
public record CreateLinkResponse(
        LinkVO link,
        boolean reused,
        String reusedCode,
        String notice,
        boolean deduplicated) {
}
