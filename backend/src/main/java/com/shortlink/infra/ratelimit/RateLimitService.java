package com.shortlink.infra.ratelimit;

import java.time.Clock;
import java.time.Duration;
import java.util.List;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Service;

/**
 * 基于 Redis 的原子令牌桶（D7）：容量 = limit，按 window 匀速补充；
 * 多实例共享配额。Redis 不可用时放行（可用性优先），并打 WARN。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RateLimitService {

    private static final DefaultRedisScript<Long> TOKEN_BUCKET_SCRIPT = new DefaultRedisScript<>("""
            local key = KEYS[1]
            local capacity = tonumber(ARGV[1])
            local refillPerSecond = tonumber(ARGV[2])
            local nowMillis = tonumber(ARGV[3])
            local ttlMillis = tonumber(ARGV[4])
            local data = redis.call('HMGET', key, 'tokens', 'ts')
            local tokens = tonumber(data[1])
            local ts = tonumber(data[2])
            if tokens == nil then tokens = capacity end
            if ts == nil then ts = nowMillis end
            local delta = (nowMillis - ts) / 1000.0
            if delta > 0 then
              tokens = math.min(capacity, tokens + delta * refillPerSecond)
            end
            local allowed = 0
            if tokens >= 1 then
              tokens = tokens - 1
              allowed = 1
            end
            redis.call('HSET', key, 'tokens', tokens, 'ts', nowMillis)
            redis.call('PEXPIRE', key, ttlMillis)
            return allowed
            """, Long.class);

    private final StringRedisTemplate redisTemplate;
    private final Clock clock;

    public boolean tryAcquire(String key, int limit, Duration window) {
        if (limit <= 0 || window == null || window.isZero() || window.isNegative()) {
            return true;
        }
        double refillPerSecond = limit / (window.toMillis() / 1000.0);
        long ttlMillis = Math.max(window.toMillis() * 2, 60_000L);
        try {
            Long allowed = redisTemplate.execute(TOKEN_BUCKET_SCRIPT, List.of(key),
                    Integer.toString(limit),
                    Double.toString(refillPerSecond),
                    Long.toString(clock.millis()),
                    Long.toString(ttlMillis));
            return allowed != null && allowed == 1L;
        } catch (Exception ex) {
            log.warn("限流依赖 Redis 不可用，本次放行: {}", ex.getMessage());
            return true;
        }
    }
}
