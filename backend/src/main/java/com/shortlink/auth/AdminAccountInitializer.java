package com.shortlink.auth;

import java.util.Locale;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.annotation.Order;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

/**
 * 启动时预置管理员账号（D-02）。
 * 规则：库中无 ADMIN 且配置了邮箱 / 口令时创建；已存在则跳过；未配置只 WARN，不阻塞启动。
 * 口令只从环境变量读取，不做一次性口令、不强制改密。
 */
@Component
@Order(1)
public class AdminAccountInitializer implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminAccountInitializer.class);

    private static final String COUNT_ADMIN_SQL = "SELECT COUNT(*) FROM users WHERE role = 'ADMIN'";
    private static final String COUNT_EMAIL_SQL = "SELECT COUNT(*) FROM users WHERE email = ?";
    private static final String INSERT_ADMIN_SQL =
            "INSERT INTO users (email, password_hash, nickname, role, status) VALUES (?, ?, ?, 'ADMIN', 'ACTIVE')";

    private final JdbcTemplate jdbcTemplate;
    private final AdminAccountProperties properties;
    private final PasswordEncoder passwordEncoder;

    public AdminAccountInitializer(JdbcTemplate jdbcTemplate,
                                   AdminAccountProperties properties,
                                   PasswordEncoder passwordEncoder) {
        this.jdbcTemplate = jdbcTemplate;
        this.properties = properties;
        this.passwordEncoder = passwordEncoder;
    }

    @Override
    public void run(ApplicationArguments args) {
        initialize();
    }

    /** 幂等：重复调用不会重复创建（测试直接调用本方法）。 */
    public void initialize() {
        String email = normalize(properties.email());
        String password = properties.password();
        if (email == null || password == null || password.isBlank()) {
            log.warn("未配置 app.admin.email / app.admin.password，跳过管理员预置（ACC-06）");
            return;
        }
        Integer adminCount = jdbcTemplate.queryForObject(COUNT_ADMIN_SQL, Integer.class);
        if (adminCount != null && adminCount > 0) {
            log.info("已存在管理员账号，跳过预置");
            return;
        }
        Integer emailCount = jdbcTemplate.queryForObject(COUNT_EMAIL_SQL, Integer.class, email);
        if (emailCount != null && emailCount > 0) {
            log.warn("邮箱 {} 已被普通账号占用，跳过管理员预置", email);
            return;
        }
        jdbcTemplate.update(INSERT_ADMIN_SQL, email, passwordEncoder.encode(password), "管理员");
        log.info("已预置管理员账号: {}", email);
    }

    private static String normalize(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return raw.trim().toLowerCase(Locale.ROOT);
    }
}
