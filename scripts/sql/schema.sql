-- ============================================================
-- 短链服务 · 数据库结构 v1.0
-- 目标数据库：MySQL 8.0
-- 字符集：utf8mb4 / utf8mb4_0900_ai_ci
-- 说明：
--   1. 全库不使用物理外键，关联由「字段 + 索引 + 应用层校验 + 事务」保证
--   2. 金额统一 DECIMAL，禁止浮点
--   3. 短码列使用 utf8mb4_bin，保证大小写敏感（Promo 与 promo 是不同短码）
--   4. 本脚本为 v1 基线；后续变更走版本化迁移，禁止手工修改生产库
-- ============================================================

SET NAMES utf8mb4;
SET FOREIGN_KEY_CHECKS = 0;

-- ------------------------------------------------------------
-- 1. users 用户与管理员
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `users` (
  `id`             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `email`          VARCHAR(120)    NOT NULL                COMMENT '登录邮箱，统一小写存储',
  `password_hash`  VARCHAR(100)    NOT NULL                COMMENT 'BCrypt 哈希',
  `nickname`       VARCHAR(50)     DEFAULT NULL            COMMENT '昵称',
  `role`           VARCHAR(20)     NOT NULL DEFAULT 'USER' COMMENT '角色：USER / ADMIN',
  `status`         VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE' COMMENT '账号状态：ACTIVE / BANNED',
  `vip_expire_at`  DATETIME        DEFAULT NULL            COMMENT 'VIP 到期时间；NULL 表示从未开通',
  `token_version`  INT UNSIGNED    NOT NULL DEFAULT 0      COMMENT '令牌版本，封禁/改密时递增',
  `ban_reason`     VARCHAR(255)    DEFAULT NULL            COMMENT '最近一次封禁原因',
  `banned_at`      DATETIME        DEFAULT NULL            COMMENT '封禁时间',
  `banned_by`      BIGINT UNSIGNED DEFAULT NULL            COMMENT '执行封禁的管理员 ID',
  `last_login_at`  DATETIME        DEFAULT NULL            COMMENT '最近登录时间',
  `created_at`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`     DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_users_email` (`email`),
  CONSTRAINT `ck_users_role`   CHECK (`role`   IN ('USER','ADMIN')),
  CONSTRAINT `ck_users_status` CHECK (`status` IN ('ACTIVE','BANNED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='用户与管理员账号';

-- ------------------------------------------------------------
-- 2. user_sessions 会话与刷新令牌
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `user_sessions` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id`     BIGINT UNSIGNED NOT NULL                COMMENT '所属用户 ID',
  `token_hash`  CHAR(64)        NOT NULL                COMMENT 'refresh token 的 SHA-256',
  `expires_at`  DATETIME        NOT NULL                COMMENT '过期时间',
  `revoked_at`  DATETIME        DEFAULT NULL            COMMENT '吊销时间；非空即失效',
  `ip`          VARCHAR(45)     DEFAULT NULL            COMMENT '签发时 IP',
  `user_agent`  VARCHAR(255)    DEFAULT NULL            COMMENT '客户端标识',
  `created_at`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_user_sessions_token_hash` (`token_hash`),
  KEY `idx_user_sessions_user` (`user_id`, `expires_at`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='会话与刷新令牌';

-- ------------------------------------------------------------
-- 3. short_links 短链
--    注意：code 使用 utf8mb4_bin，保证大小写敏感
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `short_links` (
  `id`           BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `user_id`      BIGINT UNSIGNED NOT NULL                COMMENT '归属用户 ID',
  `code`         VARCHAR(20) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '短码，大小写敏感，全局唯一',
  `target_url`   VARCHAR(2048)   NOT NULL                COMMENT '目标地址，仅 http/https',
  `remark`       VARCHAR(50)     DEFAULT NULL            COMMENT '备注',
  `expires_at`   DATETIME        DEFAULT NULL            COMMENT '到期时间；NULL 表示永久（需保持 VIP）',
  `expiry_type`  VARCHAR(20)     NOT NULL DEFAULT '1M'   COMMENT '有效期档位：7D / 1M / 3M / PERMANENT',
  `code_type`    VARCHAR(20)     NOT NULL DEFAULT 'RANDOM' COMMENT '短码类型：RANDOM / CUSTOM（转永久仅随机码）',
  `status`       VARCHAR(20)     NOT NULL DEFAULT 'ACTIVE' COMMENT '状态：ACTIVE / PAUSED / DELETED（已过期由时间派生）',
  `renew_count`  TINYINT UNSIGNED NOT NULL DEFAULT 0     COMMENT '已续期次数',
  `click_count`  BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '累计点击次数',
  `deleted_at`   DATETIME        DEFAULT NULL            COMMENT '逻辑删除时间',
  `created_at`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`   DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_short_links_code` (`code`),
  KEY `idx_short_links_user_status_created` (`user_id`, `status`, `created_at`),
  KEY `idx_short_links_user_status_expires` (`user_id`, `status`, `expires_at`),
  CONSTRAINT `ck_short_links_status` CHECK (`status` IN ('ACTIVE','PAUSED','DELETED')),
  CONSTRAINT `ck_short_links_expiry_type` CHECK (`expiry_type` IN ('7D','1M','3M','PERMANENT')),
  CONSTRAINT `ck_short_links_code_type` CHECK (`code_type` IN ('RANDOM','CUSTOM'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='短链';

-- ------------------------------------------------------------
-- 4. orders 订单
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `orders` (
  `id`                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_no`          VARCHAR(32)     NOT NULL                COMMENT '业务订单号',
  `user_id`           BIGINT UNSIGNED NOT NULL                COMMENT '下单用户 ID',
  `plan_code`         VARCHAR(20)     NOT NULL                COMMENT '套餐编码：VIP_MONTHLY / VIP_YEARLY',
  `plan_name`         VARCHAR(50)     NOT NULL                COMMENT '套餐名快照',
  `amount`            DECIMAL(10,2)   NOT NULL                COMMENT '订单金额（元）',
  `currency`          CHAR(3)         NOT NULL DEFAULT 'CNY'  COMMENT '币种',
  `provider`          VARCHAR(20)     NOT NULL                COMMENT '渠道：VIRTUAL / ALIPAY / WECHAT',
  `status`            VARCHAR(20)     NOT NULL DEFAULT 'PENDING' COMMENT '状态：PENDING / PAID / TIMEOUT / CLOSED',
  `provider_trade_no` VARCHAR(64)     DEFAULT NULL            COMMENT '渠道流水号',
  `pay_expire_at`     DATETIME        NOT NULL                COMMENT '支付截止时间',
  `paid_at`           DATETIME        DEFAULT NULL            COMMENT '支付成功时间',
  `closed_at`         DATETIME        DEFAULT NULL            COMMENT '关闭或超时时间',
  `created_at`        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_orders_order_no` (`order_no`),
  KEY `idx_orders_user_created` (`user_id`, `created_at`),
  KEY `idx_orders_user_status_created` (`user_id`, `status`, `created_at`),
  KEY `idx_orders_status_expire` (`status`, `pay_expire_at`),
  CONSTRAINT `ck_orders_status` CHECK (`status` IN ('PENDING','PAID','TIMEOUT','CLOSED')),
  CONSTRAINT `ck_orders_provider` CHECK (`provider` IN ('VIRTUAL','ALIPAY','WECHAT')),
  CONSTRAINT `ck_orders_amount` CHECK (`amount` >= 0)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='VIP 订单';

-- ------------------------------------------------------------
-- 5. payment_callbacks 支付回调记录
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `payment_callbacks` (
  `id`                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `order_no`          VARCHAR(32)     NOT NULL                COMMENT '关联订单号',
  `provider`          VARCHAR(20)     NOT NULL                COMMENT '渠道',
  `external_id`       VARCHAR(128)    NOT NULL                COMMENT '渠道通知唯一 ID（支付宝 notify_id / 微信 transaction_id / virtual notificationId），用于幂等',
  `signature_valid`   TINYINT(1)      NOT NULL DEFAULT 0      COMMENT '验签是否通过',
  `amount`            DECIMAL(10,2)   DEFAULT NULL            COMMENT '回调声明金额',
  `processing_result` VARCHAR(20)     NOT NULL                COMMENT '处理结果：SUCCESS / DUPLICATE / REJECTED',
  `fail_reason`       VARCHAR(200)    DEFAULT NULL            COMMENT '拒绝原因',
  `raw_body`          TEXT            DEFAULT NULL            COMMENT '回调原文（完整保存，用于对账与排查）',
  `created_at`        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`        DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_payment_callbacks_external` (`provider`, `external_id`),
  KEY `idx_payment_callbacks_order` (`order_no`, `created_at`),
  CONSTRAINT `ck_payment_callbacks_result` CHECK (`processing_result` IN ('SUCCESS','DUPLICATE','REJECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='支付回调记录';

-- ------------------------------------------------------------
-- 6. admin_audit_logs 管理员操作审计
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `admin_audit_logs` (
  `id`               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `operator_id`      BIGINT UNSIGNED NOT NULL                COMMENT '操作的管理员 ID',
  `target_user_id`   BIGINT UNSIGNED NOT NULL                COMMENT '被操作用户 ID',
  `action_type`      VARCHAR(30)     NOT NULL                COMMENT '操作类型：ADJUST_VIP / BAN_USER / UNBAN_USER',
  `before_expire_at` DATETIME        DEFAULT NULL            COMMENT '变更前 VIP 到期时间',
  `after_expire_at`  DATETIME        DEFAULT NULL            COMMENT '变更后 VIP 到期时间',
  `before_status`    VARCHAR(20)     DEFAULT NULL            COMMENT '变更前账号状态',
  `after_status`     VARCHAR(20)     DEFAULT NULL            COMMENT '变更后账号状态',
  `reason`           VARCHAR(255)    NOT NULL                COMMENT '操作原因（必填）',
  `created_at`       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '操作时间',
  `updated_at`       DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间（审计只增不改）',
  PRIMARY KEY (`id`),
  KEY `idx_admin_audit_logs_target` (`target_user_id`, `created_at`),
  KEY `idx_admin_audit_logs_operator` (`operator_id`, `created_at`),
  CONSTRAINT `ck_admin_audit_logs_action` CHECK (`action_type` IN ('ADJUST_VIP','BAN_USER','UNBAN_USER'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='管理员操作审计';

-- ------------------------------------------------------------
-- 7. link_click_daily 按天点击聚合
--    由点击事件消费者 UPSERT；为后续「按访问次数限制」预留时间窗
-- ------------------------------------------------------------
CREATE TABLE IF NOT EXISTS `link_click_daily` (
  `id`          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '主键',
  `link_id`     BIGINT UNSIGNED NOT NULL                COMMENT '短链 ID',
  `stat_date`   DATE            NOT NULL                COMMENT '统计日期（东八区）',
  `click_count` BIGINT UNSIGNED NOT NULL DEFAULT 0      COMMENT '当日点击次数',
  `created_at`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP COMMENT '创建时间',
  `updated_at`  DATETIME        NOT NULL DEFAULT CURRENT_TIMESTAMP ON UPDATE CURRENT_TIMESTAMP COMMENT '更新时间',
  PRIMARY KEY (`id`),
  UNIQUE KEY `uk_link_click_daily_link_date` (`link_id`, `stat_date`),
  KEY `idx_link_click_daily_date` (`stat_date`)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci COMMENT='短链按天点击聚合';

SET FOREIGN_KEY_CHECKS = 1;

-- ============================================================
-- 初始化数据
-- 说明：管理员账号的 BCrypt 哈希需在部署时生成后写入，
--       避免把开发期默认口令带进任何环境。
-- ============================================================
-- INSERT INTO `users` (`email`, `password_hash`, `nickname`, `role`, `status`)
-- VALUES ('admin@short.example.com', '<部署时替换为 BCrypt 哈希>', '管理员', 'ADMIN', 'ACTIVE');
