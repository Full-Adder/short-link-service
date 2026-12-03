package com.shortlink.support;

import java.util.concurrent.atomic.AtomicBoolean;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 测试专用：每个 JVM 首次加载 test 上下文时清空 Redis db 15。
 * 避免开发/测试库重建后，旧 userId 的 tokenVersion 缓存污染新用户（401 假失败）。
 */
@Slf4j
@Component
@Profile("test")
@Order(0)
@RequiredArgsConstructor
public class TestRedisFlusher implements ApplicationRunner {

    private static final AtomicBoolean FLUSHED = new AtomicBoolean(false);

    private final StringRedisTemplate redisTemplate;

    @Override
    public void run(ApplicationArguments args) {
        if (!FLUSHED.compareAndSet(false, true)) {
            return;
        }
        RedisConnection connection = null;
        try {
            connection = redisTemplate.getConnectionFactory().getConnection();
            connection.serverCommands().flushDb();
            log.info("测试 Redis db15 已清空");
        } catch (Exception ex) {
            log.warn("清空测试 Redis 失败: {}", ex.getMessage());
        } finally {
            if (connection != null) {
                connection.close();
            }
        }
    }
}
