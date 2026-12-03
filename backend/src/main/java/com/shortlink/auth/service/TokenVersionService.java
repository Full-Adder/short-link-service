package com.shortlink.auth.service;

import com.shortlink.auth.entity.User;
import com.shortlink.auth.mapper.UserMapper;
import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import com.shortlink.infra.cache.RedisKeys;
import java.time.Duration;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 令牌版本号（D8）：缓存在 Redis（TTL 30 分钟），miss 回源数据库；
 * Redis 不可用时降级直查，保证正确性优先于性能。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TokenVersionService {

    private static final Duration CACHE_TTL = Duration.ofMinutes(30);

    private final StringRedisTemplate redisTemplate;
    private final UserMapper userMapper;

    public int current(long userId) {
        String key = RedisKeys.userTokenVersion(userId);
        try {
            String cached = redisTemplate.opsForValue().get(key);
            if (cached != null) {
                return Integer.parseInt(cached);
            }
        } catch (Exception ex) {
            log.warn("读取令牌版本缓存失败，降级查库: {}", ex.getMessage());
        }
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ErrorCode.TOKEN_INVALID);
        }
        int tokenVersion = user.getTokenVersion() == null ? 0 : user.getTokenVersion();
        try {
            redisTemplate.opsForValue().set(key, Integer.toString(tokenVersion), CACHE_TTL);
        } catch (Exception ex) {
            log.warn("写入令牌版本缓存失败，忽略: {}", ex.getMessage());
        }
        return tokenVersion;
    }

    /** 封禁、改密等操作递增版本号后必须调用，使旧 access 立即失效。 */
    public void invalidate(long userId) {
        try {
            redisTemplate.delete(RedisKeys.userTokenVersion(userId));
        } catch (Exception ex) {
            log.warn("删除令牌版本缓存失败，依靠 TTL 收敛: {}", ex.getMessage());
        }
    }
}
