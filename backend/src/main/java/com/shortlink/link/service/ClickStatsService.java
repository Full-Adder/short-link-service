package com.shortlink.link.service;

import com.shortlink.infra.cache.RedisKeys;
import com.shortlink.infra.mq.ClickEvent;
import com.shortlink.link.entity.ShortLink;
import com.shortlink.link.mapper.ShortLinkMapper;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 点击统计消费（M08 / D6）：
 * SETNX 去重 → 复用 reset 标记过滤 → click_count 累加 + link_click_daily UPSERT。
 * 落库失败会删除去重 key 并把异常抛给容器（重试 / 死信），保证 at-least-once 不丢计数。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ClickStatsService {

    private static final Duration DEDUPE_TTL = Duration.ofHours(1);
    private static final ZoneId STAT_ZONE = ZoneId.of("Asia/Shanghai");

    private final ShortLinkMapper shortLinkMapper;
    private final StringRedisTemplate redisTemplate;

    @Transactional
    public void handle(ClickEvent event) {
        String dedupeKey = RedisKeys.clickEvent(event.eventId());
        try {
            Boolean first = redisTemplate.opsForValue().setIfAbsent(dedupeKey, "1", DEDUPE_TTL);
            if (!Boolean.TRUE.equals(first)) {
                return;
            }
        } catch (Exception ex) {
            // C-H6：去重不可用时若继续处理，容器重试会造成重复计数；让本条进入重试 / 死信
            log.warn("点击去重缓存不可用，交由容器重试: eventId={}, error={}", event.eventId(), ex.getMessage());
            throw new IllegalStateException("click dedupe unavailable", ex);
        }

        ShortLink link = shortLinkMapper.selectByCode(event.code());
        if (link == null) {
            log.debug("点击事件的短链不存在，忽略: code={}", event.code());
            return;
        }
        if (isBeforeReset(link.getId(), event.clickedAtEpochMilli())) {
            return;
        }

        try {
            LocalDate statDate = Instant.ofEpochMilli(event.clickedAtEpochMilli())
                    .atZone(STAT_ZONE).toLocalDate();
            shortLinkMapper.incrementClickCount(link.getId(), 1L);
            shortLinkMapper.upsertDailyClick(link.getId(), statDate, 1L);
        } catch (RuntimeException ex) {
            // 允许容器重投：删除去重标记，避免 at-least-once 场景丢计数
            rollbackDedupe(event.eventId());
            throw ex;
        }
    }

    /** 处理失败后释放去重标记，使重投的消息能再次计数。 */
    public void rollbackDedupe(String eventId) {
        try {
            redisTemplate.delete(RedisKeys.clickEvent(eventId));
        } catch (Exception ignored) {
            log.warn("删除点击去重标记失败: eventId={}", eventId);
        }
    }

    private boolean isBeforeReset(long linkId, long clickedAtEpochMilli) {
        try {
            String resetAt = redisTemplate.opsForValue().get(RedisKeys.clickReset(linkId));
            return resetAt != null && clickedAtEpochMilli <= Long.parseLong(resetAt);
        } catch (Exception ex) {
            log.warn("读取点击 reset 标记失败，按未复用处理: linkId={}", linkId);
            return false;
        }
    }
}
