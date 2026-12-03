package com.shortlink.link.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import java.time.LocalDateTime;
import lombok.Data;

/**
 * short_links 表映射（03 §3.3）。只有 ACTIVE / PAUSED / DELETED 三态落库；「已过期」由时间派生。
 */
@Data
@TableName("short_links")
public class ShortLink {

    @TableId(type = IdType.AUTO)
    private Long id;
    private Long userId;
    private String code;
    private String targetUrl;
    private String remark;
    private LocalDateTime expiresAt;
    private String expiryType;
    private String codeType;
    private String status;
    private Integer renewCount;
    private Long clickCount;
    private LocalDateTime deletedAt;
    private LocalDateTime createdAt;
    private LocalDateTime updatedAt;
}
