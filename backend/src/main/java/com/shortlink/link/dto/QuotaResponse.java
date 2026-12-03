package com.shortlink.link.dto;

/**
 * 池位用量（API #10）：used 含已删除与已过期；restorableCount 为可恢复条数。
 */
public record QuotaResponse(long used, long capacity, String tier, long restorableCount) {
}
