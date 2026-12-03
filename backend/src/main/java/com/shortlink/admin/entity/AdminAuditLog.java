package com.shortlink.admin.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

@Data
@TableName("admin_audit_logs")
public class AdminAuditLog {
    @TableId(type = IdType.AUTO)
    private Long id;
    private Long operatorId;
    private Long targetUserId;
    private String actionType;
    private LocalDateTime beforeExpireAt;
    private LocalDateTime afterExpireAt;
    private String beforeStatus;
    private String afterStatus;
    private String reason;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
