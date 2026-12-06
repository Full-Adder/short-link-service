package com.shortlink.link.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.shortlink.common.web.AfterCommitExecutor;
import com.shortlink.infra.cache.RedisKeys;
import com.shortlink.link.dto.LinkCacheSnapshot;
import java.time.Duration;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 跳转缓存（D3）：快照 TTL 5 分钟；负缓存 60 秒；Redis 不可用时降级查库。
 * 批量失效按用户维度（D-09）：sl:ulinks:{userId} → 逐个 DEL sl:link:{code}。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class RedirectCacheService {

    private static final Duration SNAPSHOT_TTL = Duration.ofMinutes(5);
    private static final Duration NEGATIVE_TTL = Duration.ofSeconds(60);
    private static final String NEGATIVE_VALUE = "__NULL__";

    private final StringRedisTemplate redisTemplate;
    private final ObjectMapper objectMapper;
    private final AfterCommitExecutor afterCommitExecutor;

    public CacheResult lookup(String code) {
        try {
            String value = redisTemplate.opsForValue().get(RedisKeys.link(code));
            if (value == null) {
                return CacheResult.miss();
            }
            if (NEGATIVE_VALUE.equals(value)) {
                return CacheResult.negativelyCached();
            }
            return CacheResult.hit(objectMapper.readValue(value, LinkCacheSnapshot.class));
        } catch (Exception ex) {
            log.warn("读取跳转缓存失败，降级查库: code={}, error={}", code, ex.getMessage());
            return CacheResult.miss();
        }
    }

    public void put(String code, LinkCacheSnapshot snapshot) {
        try {
            redisTemplate.opsForValue().set(
                    RedisKeys.link(code), objectMapper.writeValueAsString(snapshot), SNAPSHOT_TTL);
        } catch (Exception ex) {
            log.warn("写入跳转缓存失败（忽略）: code={}, error={}", code, ex.getMessage());
        }
    }

    public void putNegative(String code) {
        try {
            redisTemplate.opsForValue().set(RedisKeys.link(code), NEGATIVE_VALUE, NEGATIVE_TTL);
        } catch (Exception ex) {
            log.warn("写入负缓存失败（忽略）: code={}, error={}", code, ex.getMessage());
        }
    }

    public void invalidate(String code) {
        afterCommitExecutor.run(() -> deleteOnce(code));
    }

    private void deleteOnce(String code) {
        try {
            redisTemplate.delete(RedisKeys.link(code));
        } catch (Exception ex) {
            log.warn("删除跳转缓存失败（依赖 TTL 收敛）: code={}, error={}", code, ex.getMessage());
        }
    }

    /**
     * 封禁 / 会员变更时按用户批量失效（D-09）。C-H4：推迟到事务提交后，并延迟双删。
     * 封禁是安全敏感操作，缓存只能来自提交后的数据。
     */
    public void invalidateByUser(long userId) {
        afterCommitExecutor.run(() -> {
            invalidateByUserOnce(userId);
            afterCommitExecutor.runDelayed(() -> invalidateByUserOnce(userId), 500);
        });
    }

    private void invalidateByUserOnce(long userId) {
        try {
            Set<String> codes = redisTemplate.opsForSet().members(RedisKeys.userLinks(userId));
            if (codes == null || codes.isEmpty()) {
                return;
            }
            redisTemplate.delete(codes.stream().map(RedisKeys::link).toList());
            log.info("按用户批量失效短链缓存: userId={}, count={}", userId, codes.size());
        } catch (Exception ex) {
            log.warn("按用户批量失效失败（依赖 TTL 收敛）: userId={}, error={}", userId, ex.getMessage());
        }
    }

    public record CacheResult(boolean hit, boolean negative, LinkCacheSnapshot snapshot) {

        public static CacheResult miss() {
            return new CacheResult(false, false, null);
        }

        public static CacheResult negativelyCached() {
            return new CacheResult(true, true, null);
        }

        public static CacheResult hit(LinkCacheSnapshot snapshot) {
            return new CacheResult(true, false, snapshot);
        }
    }
}
