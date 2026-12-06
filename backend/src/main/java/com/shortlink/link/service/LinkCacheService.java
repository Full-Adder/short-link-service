package com.shortlink.link.service;

import com.shortlink.common.web.AfterCommitExecutor;
import com.shortlink.infra.cache.RedisKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

/**
 * 短链缓存主动失效（D3 / D-09 / C-H4）：删除跳转快照，并维护用户名下短码集合。
 * 失效动作推迟到事务提交后执行，并做延迟双删；Redis 不可用时只 WARN，依靠 5 分钟 TTL 收敛。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LinkCacheService {

    private static final long SECOND_DELETE_DELAY_MILLIS = 500;

    private final StringRedisTemplate redisTemplate;
    private final AfterCommitExecutor afterCommitExecutor;

    public void invalidate(long userId, String code) {
        afterCommitExecutor.run(() -> {
            deleteOnce(code);
            afterCommitExecutor.runDelayed(() -> deleteOnce(code), SECOND_DELETE_DELAY_MILLIS);
            rememberUserLink(userId, code);
        });
    }

    private void deleteOnce(String code) {
        try {
            redisTemplate.delete(RedisKeys.link(code));
        } catch (Exception ex) {
            log.warn("删除跳转缓存失败（依赖 TTL 收敛）: code={}, error={}", code, ex.getMessage());
        }
    }

    private void rememberUserLink(long userId, String code) {
        try {
            redisTemplate.opsForSet().add(RedisKeys.userLinks(userId), code);
        } catch (Exception ex) {
            log.warn("维护用户短码集合失败: userId={}, error={}", userId, ex.getMessage());
        }
    }
}
