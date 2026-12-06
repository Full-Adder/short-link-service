package com.shortlink.link.service;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import com.shortlink.common.error.GlobalExceptionHandler.FieldErrorItem;
import com.shortlink.common.error.GlobalExceptionHandler.ValidationErrorData;
import java.util.List;
import com.shortlink.common.web.AfterCommitExecutor;
import com.shortlink.infra.cache.RedisKeys;
import com.shortlink.link.dto.CreateLinkRequest;
import com.shortlink.link.dto.CreateLinkResponse;
import com.shortlink.link.dto.LinkVO;
import com.shortlink.link.dto.QuotaResponse;
import com.shortlink.link.entity.ShortLink;
import com.shortlink.link.mapper.ShortLinkMapper;
import com.shortlink.link.shortcode.ShortCodeService;
import com.shortlink.link.validation.TargetUrlValidator;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Locale;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 创建短链主流程（API #9）与池位查询（API #10）。
 * 规则：用户行锁内判定池位；池满复用最早失效槽位；自定义码 / 永久仅 VIP；
 * 5 秒轻量去重；创建 / 复用后清跳转缓存并维护用户名下短码集合（D-09）。
 * Redis 写入一律推迟到事务提交后（C-H4 / C-M16'），避免在 users 行锁内做远程往返。
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class LinkService {

    private static final Set<String> ALLOWED_EXPIRIES = Set.of("7D", "1M", "3M", "PERMANENT");
    private static final Duration DEDUPE_TTL = Duration.ofSeconds(5);
    private static final Duration CLICK_RESET_TTL = Duration.ofHours(1);
    private static final String REUSE_NOTICE =
            "池位已满，已复用你最早失效的短码 %s，原目标地址已被覆盖。开通 VIP 可获得 10000 个池位。";

    private final ShortLinkMapper shortLinkMapper;
    private final ShortCodeService shortCodeService;
    private final PoolService poolService;
    private final StringRedisTemplate redisTemplate;
    private final TargetUrlValidator targetUrlValidator;
    private final Clock clock;
    private final AfterCommitExecutor afterCommitExecutor;
    private final LinkCacheService linkCacheService;

    @Value("${app.short-domain:http://localhost:8080}")
    private String shortDomain;

    @Transactional
    public CreateLinkResponse create(long userId, CreateLinkRequest request) {
        String targetUrl = targetUrlValidator.validate(request.targetUrl());
        String expiry = normalizeExpiry(request.expiry());
        boolean permanent = "PERMANENT".equals(expiry);
        String customCode = blankToNull(request.code());

        if (customCode != null && !poolService.isVip(userId)) {
            throw new BizException(ErrorCode.CUSTOM_CODE_VIP_ONLY);
        }
        if (permanent && !poolService.isVip(userId)) {
            throw new BizException(ErrorCode.PERMANENT_VIP_ONLY);
        }
        if (customCode != null) {
            shortCodeService.validateCustom(customCode);
        }

        CreateLinkResponse deduplicated = tryDedupe(userId, targetUrl);
        if (deduplicated != null) {
            return deduplicated;
        }

        PoolService.UserPool pool = poolService.lockAndCheck(userId);
        if (customCode != null && !pool.vip()) {
            throw new BizException(ErrorCode.CUSTOM_CODE_VIP_ONLY);
        }
        if (permanent && !pool.vip()) {
            throw new BizException(ErrorCode.PERMANENT_VIP_ONLY);
        }

        LocalDateTime expiresAt = resolveExpiresAt(expiry);
        boolean reused = false;
        String reusedCode = null;
        String notice = null;
        ShortLink saved;

        if (pool.used() >= pool.capacity()) {
            if (customCode != null) {
                // 复用会保留旧短码，无法满足「指定自定义码」的意图
                throw new BizException(ErrorCode.POOL_FULL);
            }
            ShortLink candidate = poolService.findReuseCandidate(userId);
            if (candidate == null) {
                throw new BizException(ErrorCode.POOL_FULL);
            }
            reused = true;
            reusedCode = candidate.getCode();
            notice = String.format(REUSE_NOTICE, reusedCode);
            saved = reuseSlot(candidate, targetUrl, request.remark(), expiresAt, expiry);
        } else {
            saved = customCode == null
                    ? createWithRandomCode(userId, targetUrl, request.remark(), expiresAt, expiry)
                    : createWithCustomCode(userId, customCode, targetUrl, request.remark(), expiresAt, expiry);
        }

        afterWrite(userId, saved);
        ShortLink persisted = shortLinkMapper.selectById(saved.getId());
        return new CreateLinkResponse(
                LinkVO.from(persisted, shortDomain, persisted.getStatus(), LocalDateTime.now(clock), pool.vip()),
                reused, reusedCode, notice, false);
    }

    public QuotaResponse quota(long userId) {
        return poolService.quota(userId);
    }

    private ShortLink createWithRandomCode(long userId, String targetUrl, String remark,
                                           LocalDateTime expiresAt, String expiryType) {
        return shortCodeService.allocateRandom(
                code -> insertNew(userId, code, targetUrl, remark, expiresAt, expiryType, "RANDOM"));
    }

    private ShortLink createWithCustomCode(long userId, String code, String targetUrl, String remark,
                                           LocalDateTime expiresAt, String expiryType) {
        try {
            return insertNew(userId, code, targetUrl, remark, expiresAt, expiryType, "CUSTOM");
        } catch (DuplicateKeyException ex) {
            // 自定义短码冲突不重试（D1）：替用户换码违背意图
            throw new BizException(ErrorCode.CODE_TAKEN);
        }
    }

    private ShortLink insertNew(long userId, String code, String targetUrl, String remark,
                                LocalDateTime expiresAt, String expiryType, String codeType) {
        ShortLink link = new ShortLink();
        link.setUserId(userId);
        link.setCode(code);
        link.setTargetUrl(targetUrl);
        link.setRemark(remark);
        link.setExpiresAt(expiresAt);
        link.setExpiryType(expiryType);
        link.setCodeType(codeType);
        link.setStatus("ACTIVE");
        link.setRenewCount(0);
        link.setClickCount(0L);
        shortLinkMapper.insert(link);
        return link;
    }

    private ShortLink reuseSlot(ShortLink candidate, String targetUrl, String remark,
                                LocalDateTime expiresAt, String expiryType) {
        candidate.setTargetUrl(targetUrl);
        candidate.setRemark(remark);
        candidate.setExpiresAt(expiresAt);
        candidate.setExpiryType(expiryType);
        candidate.setStatus("ACTIVE");
        candidate.setRenewCount(0);
        candidate.setClickCount(0L);
        candidate.setDeletedAt(null);
        shortLinkMapper.update(null, new LambdaUpdateWrapper<ShortLink>()
                .eq(ShortLink::getId, candidate.getId())
                .set(ShortLink::getTargetUrl, targetUrl)
                .set(ShortLink::getRemark, remark)
                .set(ShortLink::getExpiresAt, expiresAt)
                .set(ShortLink::getExpiryType, expiryType)
                .set(ShortLink::getStatus, "ACTIVE")
                .set(ShortLink::getRenewCount, 0)
                .set(ShortLink::getClickCount, 0L)
                .set(ShortLink::getDeletedAt, null));

        int deletedRows = shortLinkMapper.deleteDailyByLinkId(candidate.getId());
        LocalDateTime resetAt = LocalDateTime.now(clock);
        afterCommitExecutor.run(() -> redisTemplate.opsForValue().set(
                RedisKeys.clickReset(candidate.getId()), Long.toString(resetAt.atZone(clock.getZone()).toInstant().toEpochMilli()), CLICK_RESET_TTL));
        log.info("池位复用: userId={}, code={}, 清除日聚合行={}", candidate.getUserId(), candidate.getCode(), deletedRows);
        return candidate;
    }

    private void afterWrite(long userId, ShortLink link) {
        linkCacheService.invalidate(userId, link.getCode());
        afterCommitExecutor.run(() -> {
            try {
                redisTemplate.opsForValue().set(
                        RedisKeys.dedupe(userId, sha256(link.getTargetUrl())),
                        Long.toString(link.getId()), DEDUPE_TTL);
            } catch (Exception ex) {
                log.warn("写入去重缓存失败（忽略）: {}", ex.getMessage());
            }
        });
    }

    private CreateLinkResponse tryDedupe(long userId, String targetUrl) {
        try {
            String cached = redisTemplate.opsForValue()
                    .get(RedisKeys.dedupe(userId, sha256(targetUrl)));
            if (cached == null) {
                return null;
            }
            ShortLink link = shortLinkMapper.selectById(Long.parseLong(cached));
            if (link == null || !link.getUserId().equals(userId) || "DELETED".equals(link.getStatus())) {
                return null;
            }
            return new CreateLinkResponse(
                    LinkVO.from(link, shortDomain, link.getStatus(), LocalDateTime.now(clock),
                            poolService.isVip(userId)), false, null, null, true);
        } catch (Exception ex) {
            log.warn("5 秒去重缓存不可用，按新建处理: {}", ex.getMessage());
            return null;
        }
    }

    private static String normalizeExpiry(String rawExpiry) {
        String expiry = rawExpiry == null ? "" : rawExpiry.trim().toUpperCase(Locale.ROOT);
        if (!ALLOWED_EXPIRIES.contains(expiry)) {
            throw new BizException(ErrorCode.VALIDATION_FAILED, "参数校验失败",
                    new ValidationErrorData(List.of(
                            new FieldErrorItem("expiry", "有效期档位必须为 7D / 1M / 3M / PERMANENT"))));
        }
        return expiry;
    }

    private LocalDateTime resolveExpiresAt(String expiry) {
        LocalDateTime now = LocalDateTime.now(clock);
        return switch (expiry) {
            case "7D" -> now.plusDays(7);
            case "1M" -> now.plusMonths(1);
            case "3M" -> now.plusMonths(3);
            case "PERMANENT" -> null;
            default -> throw new BizException(ErrorCode.VALIDATION_FAILED);
        };
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private static String sha256(String value) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(value.getBytes(StandardCharsets.UTF_8));
            StringBuilder builder = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                builder.append(Character.forDigit((b >> 4) & 0xF, 16));
                builder.append(Character.forDigit(b & 0xF, 16));
            }
            return builder.toString();
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }

}
