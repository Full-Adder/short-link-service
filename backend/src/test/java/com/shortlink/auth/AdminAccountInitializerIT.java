package com.shortlink.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

/**
 * T02 验收：预置管理员首次创建、重复启动不重复、未配置口令只跳过、邮箱冲突不覆盖。
 */
@SpringBootTest
@ActiveProfiles("test")
class AdminAccountInitializerIT {

    private static final String TEST_EMAIL = "admin-init-it@short.example.com";
    private static final String OTHER_EMAIL = "other-admin-it@short.example.com";
    private static final String PASSWORD = "Str0ngPass!";

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @BeforeEach
    void cleanUsers() {
        jdbcTemplate.update("DELETE FROM users WHERE email IN (?, ?)", TEST_EMAIL, OTHER_EMAIL);
    }

    @AfterEach
    void cleanUsersAfter() {
        cleanUsers();
    }

    @Test
    void createsAdminOnceAndStoresBcryptHash() {
        AdminAccountInitializer initializer = new AdminAccountInitializer(
                jdbcTemplate, new AdminAccountProperties(TEST_EMAIL, PASSWORD), passwordEncoder);

        initializer.initialize();
        initializer.initialize();

        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM users WHERE email = ? AND role = 'ADMIN'", Integer.class, TEST_EMAIL);
        assertThat(count).isEqualTo(1);

        String hash = jdbcTemplate.queryForObject(
                "SELECT password_hash FROM users WHERE email = ?", String.class, TEST_EMAIL);
        assertThat(hash).startsWith("$2");
        assertThat(passwordEncoder.matches(PASSWORD, hash)).isTrue();
    }

    @Test
    void skipsWhenPasswordIsMissing() {
        AdminAccountInitializer initializer = new AdminAccountInitializer(
                jdbcTemplate, new AdminAccountProperties(TEST_EMAIL, ""), passwordEncoder);

        initializer.initialize();

        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM users WHERE email = ?", Integer.class, TEST_EMAIL);
        assertThat(count).isZero();
    }

    @Test
    void skipsWhenEmailIsTakenByNormalUser() {
        jdbcTemplate.update(
                "INSERT INTO users (email, password_hash, nickname, role, status) VALUES (?, ?, ?, 'USER', 'ACTIVE')",
                TEST_EMAIL, passwordEncoder.encode(PASSWORD), "普通用户");

        AdminAccountInitializer initializer = new AdminAccountInitializer(
                jdbcTemplate, new AdminAccountProperties(TEST_EMAIL, PASSWORD), passwordEncoder);
        initializer.initialize();

        List<String> roles = jdbcTemplate.queryForList(
                "SELECT role FROM users WHERE email = ?", String.class, TEST_EMAIL);
        assertThat(roles).containsExactly("USER");
    }

    @Test
    void skipsWhenAnotherAdminAlreadyExists() {
        jdbcTemplate.update(
                "INSERT INTO users (email, password_hash, nickname, role, status) VALUES (?, ?, ?, 'ADMIN', 'ACTIVE')",
                OTHER_EMAIL, passwordEncoder.encode(PASSWORD), "已有管理员");

        AdminAccountInitializer initializer = new AdminAccountInitializer(
                jdbcTemplate, new AdminAccountProperties(TEST_EMAIL, PASSWORD), passwordEncoder);
        initializer.initialize();

        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM users WHERE email = ?", Integer.class, TEST_EMAIL);
        assertThat(count).isZero();
    }
}
