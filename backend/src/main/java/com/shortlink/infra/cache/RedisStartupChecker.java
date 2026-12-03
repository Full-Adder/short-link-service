package com.shortlink.infra.cache;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.data.redis.connection.RedisConnection;
import org.springframework.data.redis.connection.RedisConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Component;

/**
 * 启动时探测 Redis 连通性：成功打日志；失败只 WARN，不阻塞启动。
 * 运行期缓存不可用时的降级由各调用方负责（NFR-11）。
 */
@Component
@Order(2)
public class RedisStartupChecker implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(RedisStartupChecker.class);

    private final StringRedisTemplate redisTemplate;

    public RedisStartupChecker(StringRedisTemplate redisTemplate) {
        this.redisTemplate = redisTemplate;
    }

    @Override
    public void run(ApplicationArguments args) {
        RedisConnectionFactory factory = redisTemplate.getConnectionFactory();
        if (factory == null) {
            log.warn("Redis 连接工厂未配置，跳过连通性探测");
            return;
        }
        RedisConnection connection = null;
        try {
            connection = factory.getConnection();
            String pong = connection.ping();
            log.info("Redis 连接成功: {}", pong);
        } catch (Exception ex) {
            log.warn("Redis 不可用，启动继续（运行期降级查库）: {}", ex.getMessage());
        } finally {
            if (connection != null) {
                connection.close();
            }
        }
    }
}
