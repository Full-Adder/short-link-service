package com.shortlink.infra.mq;

/**
 * 点击事件（D6）：eventId 用于消费去重，clickedAt 由生产者打点（跨零点归日 / 复用 reset 判定）。
 */
public record ClickEvent(String eventId, String code, long clickedAtEpochMilli) {
}
