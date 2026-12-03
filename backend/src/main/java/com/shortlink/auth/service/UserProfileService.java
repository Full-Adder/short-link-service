package com.shortlink.auth.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.shortlink.auth.dto.UserProfileResponse;
import com.shortlink.auth.dto.UserProfileResponse.PoolInfo;
import com.shortlink.auth.dto.UserProfileResponse.VipInfo;
import com.shortlink.auth.entity.User;
import com.shortlink.auth.entity.UserSession;
import com.shortlink.auth.mapper.UserMapper;
import com.shortlink.auth.mapper.UserSessionMapper;
import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import java.time.Clock;
import java.time.LocalDateTime;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 个人资料与改密（API #5–#7）。
 * 改密：校验旧密码 → 重算 BCrypt → token_version + 1 → 删 Redis 版本缓存 →
 * 吊销除当前会话外的全部 refresh 会话（其他会话立即失效；当前会话可 refresh 换新 access）。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class UserProfileService {

    private static final long FREE_CAPACITY = 100L;
    private static final long VIP_CAPACITY = 10_000L;
    private static final String COUNT_RESTORABLE_SQL =
            "SELECT COUNT(*) FROM short_links WHERE user_id = ? "
                    + "AND (status = 'DELETED' OR (status = 'ACTIVE' AND expires_at IS NOT NULL AND expires_at <= ?))";

    private final UserMapper userMapper;
    private final UserSessionMapper userSessionMapper;
    private final PasswordEncoder passwordEncoder;
    private final TokenVersionService tokenVersionService;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    @Transactional(readOnly = true)
    public UserProfileResponse getProfile(long userId) {
        return toResponse(requireUser(userId));
    }

    @Transactional
    public UserProfileResponse updateNickname(long userId, String rawNickname) {
        User user = requireUser(userId);
        String nickname = rawNickname == null ? "" : rawNickname.trim();
        User patch = new User();
        patch.setId(userId);
        patch.setNickname(nickname);
        userMapper.updateById(patch);
        user.setNickname(nickname);
        log.info("用户更新昵称: userId={}", userId);
        return toResponse(user);
    }

    @Transactional
    public void changePassword(long userId, long currentSessionId, String oldPassword, String newPassword) {
        User user = requireUser(userId);
        if (!passwordEncoder.matches(oldPassword, user.getPasswordHash())) {
            throw new BizException(ErrorCode.BAD_CREDENTIALS);
        }
        int updated = userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getPasswordHash, passwordEncoder.encode(newPassword))
                .setSql("token_version = token_version + 1"));
        if (updated == 0) {
            throw new BizException(ErrorCode.TOKEN_INVALID);
        }
        tokenVersionService.invalidate(userId);

        LocalDateTime now = LocalDateTime.now(clock);
        LambdaUpdateWrapper<UserSession> revokeOthers = new LambdaUpdateWrapper<UserSession>()
                .eq(UserSession::getUserId, userId)
                .isNull(UserSession::getRevokedAt)
                .set(UserSession::getRevokedAt, now);
        if (currentSessionId > 0) {
            revokeOthers.ne(UserSession::getId, currentSessionId);
        }
        int revoked = userSessionMapper.update(null, revokeOthers);
        log.info("用户修改密码: userId={}, 其他会话已吊销={}", userId, revoked);
    }

    private User requireUser(long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ErrorCode.TOKEN_INVALID);
        }
        return user;
    }

    private UserProfileResponse toResponse(User user) {
        LocalDateTime now = LocalDateTime.now(clock);
        boolean isVip = user.getVipExpireAt() != null && user.getVipExpireAt().isAfter(now);
        long used = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM short_links WHERE user_id = ?", Long.class, user.getId());
        long restorableCount = jdbcTemplate.queryForObject(
                COUNT_RESTORABLE_SQL, Long.class, user.getId(), now);
        long capacity = isVip ? VIP_CAPACITY : FREE_CAPACITY;
        String tier = isVip ? "VIP" : "FREE";
        return new UserProfileResponse(
                user.getId(),
                user.getEmail(),
                user.getNickname(),
                user.getRole(),
                new VipInfo(isVip, user.getVipExpireAt()),
                new PoolInfo(used, capacity, tier, restorableCount),
                user.getCreatedAt());
    }
}
