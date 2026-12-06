# 后端（backend）

Spring Boot 3.5.6 / Java 21 / MyBatis-Plus 3.5.12 / MySQL 8.4 / Redis 8 / RabbitMQ（T09 起）。

## 前置依赖（T02 起）

- MySQL：库 `shortlink`（开发）与 `shortlink_test`（集成测试），Flyway 启动时自动建表。
- Redis：测试 profile 使用 db 15（`application-test.yml`）。
- 环境变量：`DB_URL` / `DB_USERNAME` / `DB_PASSWORD`、`REDIS_HOST` / `REDIS_PORT`、`APP_ADMIN_EMAIL` / `APP_ADMIN_PASSWORD`（预置管理员，D-02）、`APP_JWT_SECRET`（JWT 密钥，≥32 字节；生产必须覆盖，D-14）。
- 沙箱内可用工作区实例：`.local/mysql-data`（3306）、`.local/redis`（6379），不依赖 brew services。
- 短码：`shortlink.random-code-length`（默认 7）、`shortlink.reserved-codes`（17 个保留字，见 `application.yml`）。

## 构建与测试

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home
mvn test          # 单测 + 集成测试（*IT 也在此命令执行，需要 MySQL + Redis 已启动）
mvn package       # 产出 target/short-link-service-0.1.0-SNAPSHOT.jar
```

- 测试 profile：`src/test/resources/application-test.yml`，库 `shortlink_test`、Redis db 15。
- 覆盖率门槛：`jacoco:check` 随 `mvn test` 执行（LINE ≥ 80%）。
- 使用标准 Maven 本地仓库 `~/.m2/repository`，无需额外参数；若运行环境不可写该目录，可临时追加 `-Dmaven.repo.local=<任意可写目录>`。

## 运行

```bash
APP_ADMIN_EMAIL=admin@short.example.com \
APP_ADMIN_PASSWORD='AdminPass123!' \
java -jar target/short-link-service-0.1.0-SNAPSHOT.jar
curl http://localhost:8080/actuator/health     # {"status":"UP",...}
```

- Flyway 首次启动创建 7 张表；重复启动不重复执行。
- 未配置管理员邮箱 / 口令时只 WARN，不阻塞启动。
- Redis 不可用时启动不失败（WARN），运行期由调用方降级；此时 `/actuator/health` 可能为 DOWN。

只暴露 `health` 端点；`/actuator/env` 等一律 404。

## 认证接口（T03）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/v1/auth/register` | 邮箱注册；密码 8–64 位且含字母与数字 |
| POST | `/api/v1/auth/login` | 邮箱 + 密码；封禁用户 2003，密码错误 4004 |
| POST | `/api/v1/auth/refresh` | 刷新并轮换 refresh token；旧令牌立即失效 |
| POST | `/api/v1/auth/logout` | 需 access token；可选 body `{"refreshToken":"..."}` |

```bash
# 注册（返回 accessToken / refreshToken / expiresIn / user）
curl -s -X POST http://localhost:8080/api/v1/auth/register \
  -H 'Content-Type: application/json' \
  -d '{"email":"alice@example.com","password":"Str0ngPass1"}'
```

- access token：HS256，`aud=user`，2 小时；refresh token：随机串，7 天，仅 SHA-256 落库。
- 令牌版本号缓存在 Redis `sl:user:tv:{userId}`（30 分钟），封禁 / 改密后递增并删 key。
- 限流：登录 5 次/分/IP、注册 3 次/时/IP（`sl.rate-limit.rules.*` 可配，D-15）；超限 429 + 1002。

## 个人资料与改密（T04）

| 方法 | 路径 | 说明 |
|---|---|---|
| GET | `/api/v1/users/me` | 当前用户 + `vip` / `pool` 派生字段 |
| PATCH | `/api/v1/users/me` | 改昵称（1–20 字符） |
| PUT | `/api/v1/users/me/password` | 旧密码 + 新密码（8–64 位、字母数字） |

```bash
curl -s -H "Authorization: Bearer <accessToken>" http://localhost:8080/api/v1/users/me
```

- #5 返回 `vip.isVip` / `expireAt` 与 `pool.used` / `capacity` / `tier` / `restorableCount`；池位计数直接读 `short_links`（T06/T08 复用同一口径）。
- 改密后 `token_version` 递增并删 Redis key：所有旧 access 立即 401；其他会话 refresh 被吊销，当前会话用 refresh 换新 access。

## 短链接口（T06）

| 方法 | 路径 | 说明 |
|---|---|---|
| POST | `/api/v1/links` | 创建短链；`expiry` = 7D / 1M / 3M / PERMANENT；池满自动复用最早失效槽位 |
| GET | `/api/v1/links/quota` | 池位用量：used / capacity / tier / restorableCount |
| GET | `/api/v1/links` | 列表：`status`（ACTIVE / PAUSED / EXPIRED / DELETED）、`keyword`、分页 |
| GET | `/api/v1/links/{id}` | 详情；过期 410 / 3006，删除 410 / 3007，越权 404 / 2004 |
| PATCH | `/api/v1/links/{id}` | 改 targetUrl / remark / enabled；不接受 code / expiry |
| DELETE | `/api/v1/links/{id}` | 逻辑删除，不释放池位 |
| GET | `/api/v1/links/restorable` | 可恢复列表（DELETED / EXPIRED + invalidatedAt） |
| POST | `/api/v1/links/{id}/renew` | 3 月档续期 +3 月（窗口 15 天、最多 2 次、过期可续） |
| POST | `/api/v1/links/{id}/permanent` | 转永久（VIP + 随机码） |
| POST | `/api/v1/links/{id}/restore` | 恢复（重设目标与有效期，池位不变） |

- 自定义短码与 PERMANENT 仅 VIP；自定义码 8–20 位且不含保留字。
- 同用户 + 同 targetUrl 5 秒内重复提交返回首次结果（`deduplicated=true`，HTTP 200）。
- 创建限流 10 次/分钟/用户（`sl.rate-limit.rules.create`，D-15）。
- 复用后 click_count / renew_count 归零、日聚合清除，并写 `sl:click:reset:{linkId}`（D-10）。

## 跳转（T09）

- `GET /{code}`：302 + `Location`（`Cache-Control: no-store`）；已过期 / 已删除 410；暂停 / 不存在 404；IP 超限 429（空响应体）。
- 跳转缓存：快照 TTL 5 分钟，负缓存 60 秒；封禁 / 会员变更调用 `RedirectCacheService.invalidateByUser` 批量失效。
- 点击事件投递 RabbitMQ（有界队列 + 独立线程，失败丢弃计数，死信队列 `test.shortlink.click.dlq` 按前缀区分）。
- T10 消费者：批量 50 条、eventId 去重（TTL 1h）、`click_count` 累加 + `link_click_daily` UPSERT；复用 reset 前的事件丢弃，日期按事件时间归日。

## 会员与支付（T11/T12）

- `GET /api/v1/plans`：月付 19.90 / 年付 199.00。
- `POST /api/v1/orders`：下单（同套餐未超时 PENDING 返回原单）；`payParams` 按渠道返回。
- `GET /api/v1/orders` / `GET /api/v1/orders/{orderNo}`：订单列表与详情（超时惰性置 TIMEOUT）。
- `POST /api/v1/payment/callback/{provider}`：virtual / alipay / wechat；同通知重投不重复发放，不同通知命中已支付订单落 DUPLICATE。
- 30 分钟未支付订单由每分钟任务关闭；渠道配置 `payment.channels.*.enabled`。

## 管理端（T13）

- `POST /api/v1/admin/auth/login`：管理员登录，access token `aud=admin`；刷新 / 登出复用 `/auth/refresh`、`/auth/logout`。
- `GET /api/v1/admin/users`、`/users/{id}`、`POST /users/{id}/vip|ban|unban`：检索、详情、只延长 VIP、封禁解封（均写审计）。
- `GET /api/v1/admin/orders`、`/links`、`/overview`、`/links/{id}/click-trend`：只读查询，趋势缺日补 0。

## 约定（详见 docs/development/01.任务拆分与开发顺序.md §3）

- 统一响应：`{code,message,data,traceId}`，成功 `code=0`；错误码见 `common/error/ErrorCode`。
- 每个请求带 `X-Trace-Id`（响应头与响应体一致），日志 pattern 已接入 MDC。
- 时间：对外 ISO 8601 带 `+08:00`；业务代码统一注入 `Clock`，禁止 `now()`。
- 金额：`BigDecimal` + `DECIMAL(10,2)`，JSON 输出字符串。

## 前端（T14/T15）

- 目录：`frontend/`（pnpm workspace + `packages/ui` + `apps/user-web` + `apps/admin-web`）。
- 安装：`cd frontend && npx --yes pnpm@9.15.0 install`。
- 开发：`npx pnpm --filter user-web dev`（5173）、`npx pnpm --filter admin-web dev`（5174）。
- 构建：`npx pnpm -r build`（双端 `dist/`）。
- E2E：`node scripts/e2e/api-flow.mjs`；浏览器级 `scripts/e2e/browser-flow.mjs`（需 Playwright + 本机 Chrome）。
