package com.shortlink.link.service;

import com.shortlink.infra.cache.RedisKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 短链缓存主动失效（D3 / D-09）：删除跳转快照，并维护用户名下短码集合。
 * Redis 不可用时只 WARN，依靠 5 分钟 TTL 收敛。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LinkCacheService {

    private final StringRedisTemplate redisTemplate;

    public void invalidate(long userId, String code) {
        try {
            redisTemplate.delete(RedisKeys.link(code));
            redisTemplate.opsForSet().add(RedisKeys.userLinks(userId), code);
        } catch (Exception ex) {
            log.warn("短链缓存失效失败（依赖 TTL 收敛）: code={}, error={}", code, ex.getMessage());
        }
    }
}
