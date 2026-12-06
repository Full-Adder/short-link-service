package com.shortlink.admin.dto;

import com.fasterxml.jackson.annotation.JsonFormat;
import com.fasterxml.jackson.annotation.JsonProperty;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 管理端 DTO 集合（API #24–#33）。
 */
public final class AdminDtos {

    private AdminDtos() {
    }

    public record AdminUserVO(long id, String email, String nickname, String role, String status,
                              LocalDateTime vipExpireAt, @JsonProperty("isVip") boolean isVip,
                              long linkCount, LocalDateTime createdAt) {
    }

    public record AdminAuditVO(long id, long operatorId, String actionType, String reason,
                               LocalDateTime beforeExpireAt, LocalDateTime afterExpireAt,
                               String beforeStatus, String afterStatus, LocalDateTime createdAt) {
    }

    public record AdminUserDetailVO(AdminUserVO user, long orderCount, List<AdminAuditVO> recentAudits) {
    }

    /** C-M10'：到期时间上限 10 年（防止 9999 年等价永久 VIP）；原因长度与 admin_audit_logs.reason 列宽一致。 */
    public record AdminVipRequest(@NotNull LocalDateTime expireAt,
                                  @NotBlank @Size(max = 255) String reason) {
    }

    public record AdminReasonRequest(@NotBlank @Size(max = 255) String reason) {
    }

    public record AdminOrderVO(String orderNo, String userEmail, String planCode, String planName,
                               @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal amount,
                               String provider, String status, LocalDateTime payExpireAt,
                               LocalDateTime paidAt, String callbackResult, LocalDateTime createdAt) {
    }

    public record AdminLinkVO(long id, String code, String shortUrl, String ownerEmail, String targetUrl,
                              String status, LocalDateTime expiresAt, long clickCount,
                              LocalDateTime createdAt) {
    }

    public record OverviewVO(long userCount, long vipUserCount, long linkCount, long orderCount,
                             @JsonFormat(shape = JsonFormat.Shape.STRING) BigDecimal revenueThisMonth) {
    }

    public record TrendPoint(LocalDate date, long count) {
    }

    public record TrendVO(long linkId, String code, int days, long total, List<TrendPoint> points) {
    }
}
