package com.shortlink.infrastructure;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.RedisCallback;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

/**
 * T02 验收：Flyway 基线 7 张表 / 80 字段、短码大小写敏感、Redis 连通与测试库隔离。
 */
@SpringBootTest
@ActiveProfiles("test")
class SchemaIT {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private StringRedisTemplate redisTemplate;

    @Value("${spring.data.redis.database}")
    private int redisDatabase;

    @Test
    void flywayBaselineCreatesExactlySevenBusinessTables() {
        Integer tables = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.tables "
                        + "WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE' "
                        + "AND table_name <> 'flyway_schema_history'",
                Integer.class);
        assertThat(tables).isEqualTo(7);
    }

    @Test
    void schemaHasExactlyEightyColumns() {
        Integer columns = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.columns "
                        + "WHERE table_schema = DATABASE() AND table_name <> 'flyway_schema_history'",
                Integer.class);
        assertThat(columns).isEqualTo(80);
    }

    /** C-M19：V2 新增的「用户 + 状态」复合索引必须存在。 */
    @Test
    void ordersHaveUserStatusIndex() {
        Integer indexed = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM information_schema.statistics "
                        + "WHERE table_schema = DATABASE() AND table_name = 'orders' "
                        + "AND index_name = 'idx_orders_user_status_created' AND column_name IN ('user_id','status')",
                Integer.class);
        assertThat(indexed).isEqualTo(2);
    }

    @Test
    void shortLinkCodeColumnIsCaseSensitive() {
        String collation = jdbcTemplate.queryForObject(
                "SELECT collation_name FROM information_schema.columns "
                        + "WHERE table_schema = DATABASE() AND table_name = 'short_links' AND column_name = 'code'",
                String.class);
        assertThat(collation).isEqualTo("utf8mb4_bin");
    }

    @Test
    void flywayBaselineIsRecorded() {
        Integer applied = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM flyway_schema_history WHERE version = '1' AND success = 1",
                Integer.class);
        assertThat(applied).isEqualTo(1);
    }

    @Test
    void redisIsReachable() {
        String pong = redisTemplate.execute((RedisCallback<String>) connection -> connection.ping());
        assertThat(pong).isEqualTo("PONG");
    }

    @Test
    void testProfileUsesRedisDatabase15() {
        assertThat(redisDatabase).isEqualTo(15);
    }
}
