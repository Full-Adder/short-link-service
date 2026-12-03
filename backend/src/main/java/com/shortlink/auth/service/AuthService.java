package com.shortlink.auth.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.shortlink.auth.dto.AuthResponse;
import com.shortlink.auth.dto.UserSummary;
import com.shortlink.auth.entity.User;
import com.shortlink.auth.entity.UserSession;
import com.shortlink.auth.jwt.JwtProperties;
import com.shortlink.auth.jwt.JwtService;
import com.shortlink.auth.mapper.UserMapper;
import com.shortlink.auth.mapper.UserSessionMapper;
import com.shortlink.auth.security.AuthUser;
import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Locale;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 注册 / 登录 / 刷新 / 登出（API #1–#4）。
 * 规则：邮箱统一小写；refresh token 只存 SHA-256；刷新时轮换并使旧令牌立即失效；
 * 封禁用户登录返回 2003；登出不递增 tokenVersion（API #4）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuthService {

    private final UserMapper userMapper;
    private final UserSessionMapper userSessionMapper;
    private final PasswordEncoder passwordEncoder;
    private final JwtService jwtService;
    private final JwtProperties jwtProperties;
    private final RefreshTokenCodec refreshTokenCodec;
    private final Clock clock;

    @Transactional
    public AuthResponse register(String rawEmail, String rawPassword, String ip, String userAgent) {
        String email = normalizeEmail(rawEmail);
        if (userMapper.selectCount(new LambdaQueryWrapper<User>().eq(User::getEmail, email)) > 0) {
            throw new BizException(ErrorCode.EMAIL_TAKEN);
        }
        User user = new User();
        user.setEmail(email);
        user.setPasswordHash(passwordEncoder.encode(rawPassword));
        user.setRole("USER");
        user.setStatus("ACTIVE");
        user.setTokenVersion(0);
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException ex) {
            // 并发注册同一邮箱：唯一索引兜底
            throw new BizException(ErrorCode.EMAIL_TAKEN);
        }
        log.info("用户注册成功: userId={}", user.getId());
        IssuedSession session = createSession(user.getId(), ip, userAgent);
        return issueResponse(user, session);
    }

    @Transactional
    public AuthResponse loginAdmin(String rawEmail, String rawPassword, String ip, String userAgent) {
        AuthResponse response = doLogin(rawEmail, rawPassword, ip, userAgent);
        if (!"ADMIN".equals(response.user().role())) {
            throw new BizException(ErrorCode.ADMIN_PERMISSION_REQUIRED);
        }
        return response;
    }

    @Transactional
    public AuthResponse login(String rawEmail, String rawPassword, String ip, String userAgent) {
        return doLogin(rawEmail, rawPassword, ip, userAgent);
    }

    private AuthResponse doLogin(String rawEmail, String rawPassword, String ip, String userAgent) {
        String email = normalizeEmail(rawEmail);
        User user = userMapper.selectOne(new LambdaQueryWrapper<User>().eq(User::getEmail, email));
        if (user == null || !passwordEncoder.matches(rawPassword, user.getPasswordHash())) {
            throw new BizException(ErrorCode.BAD_CREDENTIALS);
        }
        if ("BANNED".equals(user.getStatus())) {
            throw new BizException(ErrorCode.ACCOUNT_BANNED);
        }
        User patch = new User();
        patch.setId(user.getId());
        patch.setLastLoginAt(LocalDateTime.now(clock));
        userMapper.updateById(patch);

        IssuedSession session = createSession(user.getId(), ip, userAgent);
        return issueResponse(user, session);
    }

    @Transactional
    public AuthResponse refresh(String rawRefreshToken, String ip, String userAgent) {
        String tokenHash = refreshTokenCodec.sha256(rawRefreshToken);
        UserSession session = userSessionMapper.selectOne(
                new LambdaQueryWrapper<UserSession>().eq(UserSession::getTokenHash, tokenHash));
        LocalDateTime now = LocalDateTime.now(clock);
        if (session == null || session.getRevokedAt() != null || !session.getExpiresAt().isAfter(now)) {
            throw new BizException(ErrorCode.TOKEN_INVALID);
        }
        int revoked = revokeIfActive(session.getId(), now);
        if (revoked == 0) {
            // 并发刷新：同一 refresh token 只能成功一次
            throw new BizException(ErrorCode.TOKEN_INVALID);
        }
        User user = userMapper.selectById(session.getUserId());
        if (user == null) {
            throw new BizException(ErrorCode.TOKEN_INVALID);
        }
        if ("BANNED".equals(user.getStatus())) {
            throw new BizException(ErrorCode.ACCOUNT_BANNED);
        }
        IssuedSession newSession = createSession(user.getId(), ip, userAgent);
        return issueResponse(user, newSession);
    }

    @Transactional
    public void logout(AuthUser authUser, String rawRefreshToken) {
        LocalDateTime now = LocalDateTime.now(clock);
        if (rawRefreshToken != null && !rawRefreshToken.isBlank()) {
            String tokenHash = refreshTokenCodec.sha256(rawRefreshToken);
            UserSession session = userSessionMapper.selectOne(new LambdaQueryWrapper<UserSession>()
                    .eq(UserSession::getTokenHash, tokenHash)
                    .eq(UserSession::getUserId, authUser.userId()));
            if (session != null) {
                revokeIfActive(session.getId(), now);
            }
            return;
        }
        if (authUser.sessionId() > 0) {
            revokeIfActive(authUser.sessionId(), now);
        }
    }

    private AuthResponse issueResponse(User user, IssuedSession session) {
        int tokenVersion = user.getTokenVersion() == null ? 0 : user.getTokenVersion();
        String accessToken = jwtService.issueAccessToken(user.getId(), session.sessionId(), tokenVersion, user.getRole());
        UserSummary summary = new UserSummary(user.getId(), user.getEmail(), user.getNickname(), user.getRole());
        return new AuthResponse(accessToken, session.refreshToken(), jwtService.accessTokenSeconds(), summary);
    }

    private IssuedSession createSession(long userId, String ip, String userAgent) {
        String rawRefreshToken = refreshTokenCodec.newToken();
        LocalDateTime now = LocalDateTime.now(clock);
        UserSession session = new UserSession();
        session.setUserId(userId);
        session.setTokenHash(refreshTokenCodec.sha256(rawRefreshToken));
        session.setExpiresAt(now.plus(jwtProperties.refreshTokenTtl()));
        session.setIp(truncate(ip, 45));
        session.setUserAgent(truncate(userAgent, 255));
        userSessionMapper.insert(session);
        return new IssuedSession(session.getId(), rawRefreshToken);
    }

    private int revokeIfActive(long sessionId, LocalDateTime now) {
        return userSessionMapper.update(null, new LambdaUpdateWrapper<UserSession>()
                .eq(UserSession::getId, sessionId)
                .isNull(UserSession::getRevokedAt)
                .set(UserSession::getRevokedAt, now));
    }

    private static String normalizeEmail(String rawEmail) {
        return rawEmail == null ? null : rawEmail.trim().toLowerCase(Locale.ROOT);
    }

    private static String truncate(String value, int maxLength) {
        if (value == null) {
            return null;
        }
        return value.length() <= maxLength ? value : value.substring(0, maxLength);
    }

    private record IssuedSession(long sessionId, String refreshToken) {
    }
}
