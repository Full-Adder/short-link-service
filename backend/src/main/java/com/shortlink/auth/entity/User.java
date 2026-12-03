package com.shortlink.auth.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * users 表映射（03 §3.1）。管理员同表，靠 role 区分。
 */
@Data
@TableName("users")
public class User {

    @TableId(type = IdType.AUTO)
    private Long id;
    private String email;
    private String passwordHash;
    private String nickname;
    private String role;
    private String status;
    private LocalDateTime vipExpireAt;
    private Integer tokenVersion;
    private String banReason;
    private LocalDateTime bannedAt;
    private Long bannedBy;
    private LocalDateTime lastLoginAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
