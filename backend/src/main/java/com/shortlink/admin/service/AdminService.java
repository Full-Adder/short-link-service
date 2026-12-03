package com.shortlink.admin.service;

import com.baomidou.mybatisplus.core.conditions.query.QueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.shortlink.admin.dto.AdminDtos.AdminAuditVO;
import com.shortlink.admin.dto.AdminDtos.AdminLinkVO;
import com.shortlink.admin.dto.AdminDtos.AdminOrderVO;
import com.shortlink.admin.dto.AdminDtos.AdminUserDetailVO;
import com.shortlink.admin.dto.AdminDtos.AdminUserVO;
import com.shortlink.admin.dto.AdminDtos.OverviewVO;
import com.shortlink.admin.dto.AdminDtos.TrendPoint;
import com.shortlink.admin.dto.AdminDtos.TrendVO;
import com.shortlink.admin.entity.AdminAuditLog;
import com.shortlink.admin.mapper.AdminAuditLogMapper;
import com.shortlink.auth.entity.User;
import com.shortlink.auth.mapper.UserMapper;
import com.shortlink.common.api.PageResponse;
import com.shortlink.common.error.BizException;
import com.shortlink.common.error.ErrorCode;
import com.shortlink.link.entity.ShortLink;
import com.shortlink.link.mapper.ShortLinkMapper;
import com.shortlink.link.service.RedirectCacheService;
import com.shortlink.membership.service.MembershipService;
import com.shortlink.payment.entity.Order;
import com.shortlink.payment.entity.PaymentCallback;
import com.shortlink.payment.mapper.OrderMapper;
import com.shortlink.payment.mapper.PaymentCallbackMapper;
import com.shortlink.auth.service.TokenVersionService;
import java.math.BigDecimal;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * 管理端（M07 / API #24–#33）：用户检索 / 详情 / 调 VIP / 封禁解封 / 订单 / 短链只读 / 概览 / 趋势。
 * 所有人工干预写 admin_audit_logs；封禁递增 tokenVersion 并按用户批量失效跳转缓存。
 */
@Service
@RequiredArgsConstructor
public class AdminService {

    private static final Set<String> USER_STATUSES = Set.of("ACTIVE", "BANNED");
    private static final Set<String> ORDER_STATUSES = Set.of("PENDING", "PAID", "TIMEOUT", "CLOSED");
    private static final ZoneId ZONE = ZoneId.of("Asia/Shanghai");

    private final UserMapper userMapper;
    private final ShortLinkMapper shortLinkMapper;
    private final OrderMapper orderMapper;
    private final PaymentCallbackMapper paymentCallbackMapper;
    private final AdminAuditLogMapper auditLogMapper;
    private final MembershipService membershipService;
    private final TokenVersionService tokenVersionService;
    private final RedirectCacheService redirectCacheService;
    private final JdbcTemplate jdbcTemplate;
    private final Clock clock;

    @Value("${app.short-domain:http://localhost:8080}")
    private String shortDomain;

    public PageResponse<AdminUserVO> listUsers(String keyword, String status, Boolean vip, int page, int size) {
        validatePage(page, size);
        String filterStatus = status == null || status.isBlank() ? null : status.toUpperCase(Locale.ROOT);
        if (filterStatus != null && !USER_STATUSES.contains(filterStatus)) {
            throw new BizException(ErrorCode.VALIDATION_FAILED);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        QueryWrapper<User> wrapper = new QueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            String trimmed = keyword.trim();
            wrapper.and(q -> {
                if (trimmed.chars().allMatch(Character::isDigit) && trimmed.length() < 19) {
                    q.eq("id", Long.parseLong(trimmed)).or().likeRight("email", trimmed);
                } else {
                    q.likeRight("email", trimmed);
                }
            });
        }
        if (filterStatus != null) {
            wrapper.eq("status", filterStatus);
        }
        if (vip != null) {
            if (vip) {
                wrapper.gt("vip_expire_at", now);
            } else {
                wrapper.and(q -> q.isNull("vip_expire_at").or().le("vip_expire_at", now));
            }
        }
        wrapper.orderByDesc("created_at");
        Page<User> result = userMapper.selectPage(new Page<>(page, size), wrapper);
        Map<Long, Long> linkCounts = countLinks(result.getRecords().stream().map(User::getId).toList());
        List<AdminUserVO> list = result.getRecords().stream()
                .map(user -> toUserVO(user, linkCounts.getOrDefault(user.getId(), 0L), now)).toList();
        return PageResponse.of(result.getCurrent(), result.getSize(), result.getTotal(), list);
    }

    public AdminUserDetailVO userDetail(long userId) {
        User user = requireUser(userId);
        LocalDateTime now = LocalDateTime.now(clock);
        long linkCount = shortLinkMapper.countByUser(userId);
        long orderCount = orderMapper.selectCount(new QueryWrapper<Order>().eq("user_id", userId));
        List<AdminAuditVO> audits = auditLogMapper.selectList(new QueryWrapper<AdminAuditLog>()
                        .eq("target_user_id", userId).orderByDesc("created_at").last("LIMIT 10"))
                .stream().map(this::toAuditVO).toList();
        return new AdminUserDetailVO(toUserVO(user, linkCount, now), orderCount, audits);
    }

    @Transactional
    public AdminUserVO adjustVip(long operatorId, long userId, LocalDateTime expireAt, String reason) {
        User target = requireUser(userId);
        if (reason == null || reason.isBlank()) {
            throw new BizException(ErrorCode.VALIDATION_FAILED);
        }
        LocalDateTime before = target.getVipExpireAt();
        membershipService.setExpireAt(userId, expireAt);
        audit(operatorId, userId, "ADJUST_VIP", before, expireAt, target.getStatus(), target.getStatus(), reason);
        User updated = requireUser(userId);
        return toUserVO(updated, shortLinkMapper.countByUser(userId), LocalDateTime.now(clock));
    }

    @Transactional
    public void ban(long operatorId, long userId, String reason) {
        User target = requireUser(userId);
        if (!USER_STATUSES.contains(target.getStatus())) {
            throw new BizException(ErrorCode.VALIDATION_FAILED);
        }
        if ("ADMIN".equals(target.getRole())) {
            throw new BizException(ErrorCode.VALIDATION_FAILED);
        }
        LocalDateTime now = LocalDateTime.now(clock);
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getStatus, "BANNED")
                .set(User::getBanReason, reason)
                .set(User::getBannedAt, now)
                .set(User::getBannedBy, operatorId)
                .setSql("token_version = token_version + 1"));
        tokenVersionService.invalidate(userId);
        redirectCacheService.invalidateByUser(userId);
        audit(operatorId, userId, "BAN_USER", target.getVipExpireAt(), target.getVipExpireAt(),
                target.getStatus(), "BANNED", reason);
    }

    @Transactional
    public void unban(long operatorId, long userId, String reason) {
        User target = requireUser(userId);
        LocalDateTime now = LocalDateTime.now(clock);
        userMapper.update(null, new LambdaUpdateWrapper<User>()
                .eq(User::getId, userId)
                .set(User::getStatus, "ACTIVE")
                .set(User::getBanReason, null)
                .set(User::getBannedAt, null)
                .set(User::getBannedBy, null)
                .setSql("token_version = token_version + 1"));
        tokenVersionService.invalidate(userId);
        redirectCacheService.invalidateByUser(userId);
        audit(operatorId, userId, "UNBAN_USER", target.getVipExpireAt(), target.getVipExpireAt(),
                target.getStatus(), "ACTIVE", reason);
    }

    public PageResponse<AdminOrderVO> listOrders(String orderNo, String userEmail, String status,
                                                 String provider, int page, int size) {
        validatePage(page, size);
        String filterStatus = status == null || status.isBlank() ? null : status.toUpperCase(Locale.ROOT);
        if (filterStatus != null && !ORDER_STATUSES.contains(filterStatus)) {
            throw new BizException(ErrorCode.VALIDATION_FAILED);
        }
        List<Long> userIds = null;
        if (userEmail != null && !userEmail.isBlank()) {
            userIds = userMapper.selectList(new QueryWrapper<User>().likeRight("email", userEmail.trim()))
                    .stream().map(User::getId).toList();
            if (userIds.isEmpty()) {
                return PageResponse.of(page, size, 0, List.of());
            }
        }
        QueryWrapper<Order> wrapper = new QueryWrapper<>();
        if (orderNo != null && !orderNo.isBlank()) {
            wrapper.likeRight("order_no", orderNo.trim());
        }
        if (userIds != null) {
            wrapper.in("user_id", userIds);
        }
        if (filterStatus != null) {
            wrapper.eq("status", filterStatus);
        }
        if (provider != null && !provider.isBlank()) {
            wrapper.eq("provider", provider.toUpperCase(Locale.ROOT));
        }
        wrapper.orderByDesc("created_at");
        Page<Order> result = orderMapper.selectPage(new Page<>(page, size), wrapper);
        Map<Long, String> emails = userEmails(result.getRecords().stream().map(Order::getUserId).toList());
        Map<String, String> callbackResults = callbackResults(
                result.getRecords().stream().map(Order::getOrderNo).toList());
        List<AdminOrderVO> list = result.getRecords().stream().map(order -> new AdminOrderVO(
                order.getOrderNo(), emails.get(order.getUserId()), order.getPlanCode(), order.getPlanName(),
                order.getAmount(), order.getProvider(), order.getStatus(), order.getPayExpireAt(),
                order.getPaidAt(), callbackResults.get(order.getOrderNo()), order.getCreatedAt())).toList();
        return PageResponse.of(result.getCurrent(), result.getSize(), result.getTotal(), list);
    }

    public PageResponse<AdminLinkVO> listLinks(String keyword, String status, int page, int size) {
        validatePage(page, size);
        QueryWrapper<ShortLink> wrapper = new QueryWrapper<>();
        if (keyword != null && !keyword.isBlank()) {
            String trimmed = keyword.trim();
            List<Long> userIds = userMapper.selectList(new QueryWrapper<User>().likeRight("email", trimmed))
                    .stream().map(User::getId).toList();
            wrapper.and(q -> {
                q.likeRight("code", trimmed);
                if (!userIds.isEmpty()) {
                    q.or().in("user_id", userIds);
                }
            });
        }
        if (status != null && !status.isBlank()) {
            wrapper.eq("status", status.toUpperCase(Locale.ROOT));
        }
        wrapper.orderByDesc("created_at");
        Page<ShortLink> result = shortLinkMapper.selectPage(new Page<>(page, size), wrapper);
        Map<Long, String> emails = userEmails(result.getRecords().stream().map(ShortLink::getUserId).toList());
        List<AdminLinkVO> list = result.getRecords().stream().map(link -> new AdminLinkVO(
                link.getId(), link.getCode(), shortDomain + "/" + link.getCode(),
                emails.get(link.getUserId()), link.getTargetUrl(), link.getStatus(), link.getExpiresAt(),
                link.getClickCount() == null ? 0 : link.getClickCount(), link.getCreatedAt())).toList();
        return PageResponse.of(result.getCurrent(), result.getSize(), result.getTotal(), list);
    }

    public OverviewVO overview() {
        LocalDateTime monthStart = LocalDate.now(ZONE).withDayOfMonth(1).atStartOfDay();
        long userCount = count("SELECT COUNT(*) FROM users");
        long vipCount = count("SELECT COUNT(*) FROM users WHERE vip_expire_at > NOW()");
        long linkCount = count("SELECT COUNT(*) FROM short_links");
        long orderCount = count("SELECT COUNT(*) FROM orders");
        BigDecimal revenue = jdbcTemplate.queryForObject(
                "SELECT COALESCE(SUM(amount), 0) FROM orders WHERE status = 'PAID' AND paid_at >= ?",
                BigDecimal.class, monthStart);
        return new OverviewVO(userCount, vipCount, linkCount, orderCount,
                revenue == null ? BigDecimal.ZERO : revenue);
    }

    public TrendVO clickTrend(long linkId, int days) {
        if (days < 1 || days > 90) {
            throw new BizException(ErrorCode.VALIDATION_FAILED);
        }
        ShortLink link = shortLinkMapper.selectById(linkId);
        if (link == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND);
        }
        LocalDate end = LocalDate.now(ZONE);
        LocalDate start = end.minusDays(days - 1L);
        Map<LocalDate, Long> counts = new HashMap<>();
        jdbcTemplate.query("SELECT stat_date, click_count FROM link_click_daily "
                        + "WHERE link_id = ? AND stat_date BETWEEN ? AND ?",
                rs -> {
                    counts.put(rs.getObject("stat_date", LocalDate.class), rs.getLong("click_count"));
                }, linkId, start, end);
        List<TrendPoint> points = new ArrayList<>();
        long total = 0;
        for (LocalDate date = start; !date.isAfter(end); date = date.plusDays(1)) {
            long count = counts.getOrDefault(date, 0L);
            total += count;
            points.add(new TrendPoint(date, count));
        }
        return new TrendVO(linkId, link.getCode(), days, total, points);
    }

    private void audit(long operatorId, long targetUserId, String action, LocalDateTime beforeExpire,
                       LocalDateTime afterExpire, String beforeStatus, String afterStatus, String reason) {
        AdminAuditLog log = new AdminAuditLog();
        log.setOperatorId(operatorId);
        log.setTargetUserId(targetUserId);
        log.setActionType(action);
        log.setBeforeExpireAt(beforeExpire);
        log.setAfterExpireAt(afterExpire);
        log.setBeforeStatus(beforeStatus);
        log.setAfterStatus(afterStatus);
        log.setReason(reason);
        auditLogMapper.insert(log);
    }

    private AdminUserVO toUserVO(User user, long linkCount, LocalDateTime now) {
        boolean vip = user.getVipExpireAt() != null && user.getVipExpireAt().isAfter(now);
        return new AdminUserVO(user.getId(), user.getEmail(), user.getNickname(), user.getRole(),
                user.getStatus(), user.getVipExpireAt(), vip, linkCount, user.getCreatedAt());
    }

    private AdminAuditVO toAuditVO(AdminAuditLog log) {
        return new AdminAuditVO(log.getId(), log.getOperatorId(), log.getActionType(), log.getReason(),
                log.getBeforeExpireAt(), log.getAfterExpireAt(), log.getBeforeStatus(),
                log.getAfterStatus(), log.getCreatedAt());
    }

    private User requireUser(long userId) {
        User user = userMapper.selectById(userId);
        if (user == null) {
            throw new BizException(ErrorCode.RESOURCE_NOT_FOUND);
        }
        return user;
    }

    private Map<Long, Long> countLinks(List<Long> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        String in = userIds.stream().map(String::valueOf).collect(Collectors.joining(","));
        Map<Long, Long> counts = new HashMap<>();
        jdbcTemplate.query("SELECT user_id, COUNT(*) AS cnt FROM short_links WHERE user_id IN (" + in + ") GROUP BY user_id",
                rs -> {
                    counts.put(rs.getLong("user_id"), rs.getLong("cnt"));
                });
        return counts;
    }

    private Map<Long, String> userEmails(List<Long> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        return userMapper.selectBatchIds(userIds.stream().distinct().toList()).stream()
                .collect(Collectors.toMap(User::getId, User::getEmail));
    }

    private Map<String, String> callbackResults(List<String> orderNos) {
        if (orderNos.isEmpty()) {
            return Map.of();
        }
        String in = orderNos.stream().map(no -> "'" + no + "'").collect(Collectors.joining(","));
        Map<String, String> results = new LinkedHashMap<>();
        jdbcTemplate.query("SELECT order_no, processing_result FROM payment_callbacks WHERE order_no IN ("
                        + in + ") ORDER BY id",
                rs -> {
                    results.put(rs.getString("order_no"), rs.getString("processing_result"));
                });
        return results;
    }

    private long count(String sql) {
        Long value = jdbcTemplate.queryForObject(sql, Long.class);
        return value == null ? 0 : value;
    }

    private static void validatePage(int page, int size) {
        if (page < 1 || size < 1 || size > 100) {
            throw new BizException(ErrorCode.VALIDATION_FAILED);
        }
    }
}
