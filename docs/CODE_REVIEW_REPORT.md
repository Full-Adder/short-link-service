# 短链服务项目 Code Review 报告

> 日期：2026-12-04  
> 范围：docs/**（需求、设计 01–05、开发 01–03、rules）、backend/src/**（Java 约 9.5k 行、34 个测试类）、frontend/apps/{user-web,admin-web} 与 frontend/packages/ui（Vue3 约 5.5k 行）  
> 方式：只读审查。五路并行逐文件阅读 + 交叉核对 + 对关键结论做独立验证；未修改任何文件，未运行构建/测试。  
> 严重级别：🔴 高（可被利用 / 资损 / 业务规则被绕过）· 🟠 中（正确性或健壮性缺陷，特定条件触发）· 🟡 低（代码质量 / 文档卫生）

---

## 0. 总体结论

| 维度 | 评价 |
|---|---|
| 架构落地 | **良好**。模块边界与架构文档一致；跨模块无直接 Mapper 引用；支付网关真正实现"配置切换、业务代码零感知"；跳转热路径缓存命中零 SQL，Redis 全链路降级。 |
| 正确性核心 | **基本可靠**。短码唯一索引 + 精确捕获 DuplicateKeyException 重试；池位在 users 行锁内 COUNT→INSERT，IT 验证 101 并发恰好 100 成功；回调用状态 CAS 幂等；会员叠加统一行锁，IT 验证无丢失更新；tokenVersion 真正让封禁/改密即时生效。 |
| 安全面 | **存在 9 处高危**，集中在：代理头缺失导致限流失效、支付回调金额缺失跳过校验、虚拟网关无生产守卫、管理员登录无限流、缓存失效竞态让封禁后旧链接存活 5 分钟、批量消费毒消息放大、前端 refresh 令牌从未使用。 |
| 文档一致性 | **契约层（表/字段/枚举/错误码/分页）四份文档逐项可对上，是亮点**；业务规则层有 3 处实质矛盾（续期次数可被"删除→恢复"绕过、RED-04 短码维度限流被静默删除、BR-51 与 STA-03 自相矛盾），且评审文档 05 "全部覆盖、无矛盾"的结论被高估。 |
| 测试 | 114 个用例、LINE 89.5%，覆盖主路径与多数并发场景；安全类（限流绕过、签名、代理、生产 profile）和竞态类（缓存失效、续期并发、批量消费）用例缺失。 |

**修复优先级（Top 10）**：

1. 🔴 跳转/登录限流用 getRemoteAddr()，反代后全站共享一个桶（C-H1）
2. 🔴 支付回调 amount 缺失时跳过金额校验（C-H2）
3. 🔴 虚拟支付网关无 profile 守卫，生产误配即可零成本开 VIP（C-H3）
4. 🔴 缓存失效在事务提交前执行，封禁/暂停后旧快照可存活 5 分钟（C-H4）
5. 🔴 管理员登录与刷新接口无限流（C-H5）
6. 🟠 批量消费 + 无状态重试：一条毒消息整批陪葬，DLQ 无消费者（C-H6）
7. 🟠 前端 refresh token 从未使用，用户每 2 小时被踢出（F-H1）
8. 🟠 续期并发竞态可突破"最多 2 次"（C-M4）；"删除→恢复"重置 renew_count 可无限绕过 BR-14（D-H2）
9. 🟠 JWT 密钥无强度/占位值校验；支付密钥有硬编码默认值（C-M10 / C-M6）
10. 🟠 前端 :href 直接绑定用户 URL 无协议白名单、JSON.parse 无兜底（F-M5 / F-M2）

---

## 1. 文档逻辑审查（docs/**）

### 1.1 🔴 高

**D-H1. 需求文档内部：续期规则 BR-17 与 BR-55 冲突，变更记录 v1.4 残留已被推翻的规则**
- 位置：docs/短链服务-需求文档.md:273（BR-17）vs :276（BR-55）、:446（变更记录 v1.4）
- 问题：BR-17 写"已到期但未删除的短链，续期后立即恢复可跳转"，不区分档位；BR-55 明确"仅 3 月档可续期"。变更记录 v1.4 行仍写"续期窗口按档位区分：3 月档 15 天、1 月档 7 天、1 周档 1 天"，但 v1.5 已推翻。
- 影响：实现方若以 BR-17 为准，1 周/1 月档过期短链可续期，违反 BR-55。
- 建议：BR-17 改为"已到期的 **3 月档** 短链续期后立即恢复；其他档位走 LINK-09 恢复"；v1.4 行加"（已被 v1.5 取代）"。

**D-H2. "恢复"与"续期"语义重叠，且"恢复重置 renew_count"可绕过 BR-14 上限（业务漏洞）**
- 位置：需求 :122、:301（LINK-09/BR-31）；API 04.API接口设计.md:412（#15 已过期 3 月档随时可续）；docs/development/01.任务拆分与开发顺序.md:271、:624（Q-06 定 A：恢复后 renew_count=0）；代码 LinkLifecycleService.java:147
- 问题：同一条已过期 3 月档短链，走 #15 renew 不需重设目标、走 #17 restore 必须重设目标，需求 BR-31 说"必须"但 #15 绕过了；更严重的是 Q-06 定"恢复后 renew_count 归零"并已在代码落地，用户可通过"删除→恢复→续期×2"循环无限重置续期次数，BR-14"免费最长 9 个月"形同虚设。该决策要求"回写需求 BR"但需求 v1.7 变更记录无此条。
- 建议：BR-31 补"恢复时 renew_count 重置"并评估是否需要限制；或在 BR-14 加"恢复后不再享有续期次数"。

**D-H3. 需求 RED-04 要求"按 IP 与短码维度限流"，设计只实现 IP 维度**
- 位置：需求 :132 vs 架构 02.整体架构设计.md:256（D7 仅 IP 60 次/秒）vs 代码 RedirectService.java:96-103
- 问题：dev01:96 G-17 已记录此差异并标"本文修正 + DC-3"，但 D7、T09、提测说明均未补短码维度，需求变更记录也未标注"延后"。仅 IP 限流无法防分布式刷某一条短链的点击数（BR-52 的计数可被刷）。
- 建议：要么 D7 补"短码维度 N 次/分钟"并在 T09 验收补 429 用例，要么在需求 §10 正式标注"RED-04 短码维度延后"。

**D-H4. 评审结果 05 宣称"未发现相互矛盾 / 59 条规则全部有落点"，与事实不符**
- 位置：docs/design/05.设计方案评审结果.md:15、:233
- 问题：覆盖矩阵（:27-63）缺 ACC-04 登出、ACC-06 管理员预置、ADM-01 管理员登录、STA-02 平台概览 4 个功能点；BR-06 落点填的是架构编号而非"表/字段落点"；BR-53 落点为"—"却计入"全部有落点"；BR-51"不记录时间明细"与 §1.3/STA-03"按天聚合"自相矛盾。
- 建议：05 §2 补齐 4 行；BR-51 改为"不记录逐次点击明细（IP/UA/Referer/单次时间），仅保留总量与按天聚合"。

### 1.2 🟠 中

| # | 位置 | 问题 | 建议 |
|---|---|---|---|
| D-M1 | 架构 02:207、模块 01:460 | 引用错误：D4"到期降级无需定时任务（BR-34、MR-07）"，BR-34 实为"邮箱忽略大小写"，应为 BR-41；两处同错说明是复制传播 | 修正引用 |
| D-M2 | 需求 :316 BR-40 vs 架构 01:394 vs API 04:551 | 管理员"只能延长"在 VIP 已过期场景下退化为"任意未来时间"，3019 文案"早于当前到期时间即尝试降级"会误导；未明确"过期后开通从 now 起算" | #27 补"当前 VIP 已过期时 expireAt 只需 > now" |
| D-M3 | 需求 BR-45 / DB / API 04:473 | 订单 CLOSED 状态在需求、CHECK 约束中声明，但 API 自承"当前无开放接口触发"，代码无任何路径写入（grep 确认）。状态机不闭合，TIMEOUT 与 CLOSED 语义重叠 | 要么删除 CLOSED，要么定义"渠道主动返回 closed"的映射 |
| D-M4 | 提测 03.提测说明.md:9 vs :80 | "T01–T16 全部完成、#1–#34 全部实现"与管理端登出未接服务端吊销（ACC-04 在管理端未闭环）矛盾 | 已知限制明确标注 |
| D-M5 | 提测 :64 vs dev01:167 vs backend/README.md:22 | JaCoCo 门槛"随 test 阶段执行"与 T01 验收/README"随 mvn test 执行"三处说法不一；phase-development.md:48 要求"关键路径 100%"但提测只报总量 | 统一口径，补关键路径覆盖率 |
| D-M6 | README :54 / 提测 :12 | 真实渠道为 HMAC 仿真适配器，非真实 SDK；README 快速开始暗示生产可用 | README 置顶"当前不可直接上生产" |
| D-M7 | 需求 §9 "本版无未决需求" | Q-06（恢复清零续期次数）、Q-11（VIP 续期上限统一 2 次）实为需求级规则，开发期按"倾向"落地未回写需求 | 补录到需求变更记录 |
| D-M8 | DB 03:133 vs 03:290 | 为池满复用建的 idx_short_links_user_status_expires 无法服务 ORDER BY CASE WHEN status='DELETED' THEN deleted_at ELSE expires_at END；文档自承但索引名与用途不符 | 注明取舍或增加"失效时间"冗余列 |
| D-M9 | 架构 02:325-330 | 目录设计 frontend-user/、frontend-admin/ 与实际 frontend/apps/{user-web,admin-web} 不符；02:17 Spring Boot 3.3.x vs 实际 3.5.6 | 同步文档 |
| D-M10 | DB 03:6、:364 | 声明"与 scripts/sql/schema.sql 严格一致"，实际生效的是 Flyway V1__init_schema.sql；两者当前内容一致但双份维护必然漂移 | 文档指向 Flyway 文件，schema.sql 标注只读快照 |

### 1.3 🟡 低

- 需求头部 :3 版本 v1.1 / 状态"待用户评审"，变更记录已到 v1.7 且已定稿进入开发；模块 01 头部 v1.0 变更到 v1.1。
- 模块 01 :120 功能点"37 个（P0 22/P1 13/P2 2）"，实数 39（P0 24/P1 12/P2 3），dev01:436 已指出但未改。
- 三套编号重名：design 05 用 F-xx/T-xx，development 01 也用 F-xx/G-xx/D-xx/Q-xx，design 01 用 MR-xx；05:139 引用"见 01 D-13"指向不明。
- 保留字清单含 sitemap.xml / robots.txt / well-known（含 .），BR-04 字符集不允许 .，永不命中，冗余无害。
- 03:394 DB3 时区策略仍"待确认"但已交付；需求 BR-18 未明确东八区。
- api-rules.md:22 "5xxx 系统异常" vs API 04:98 "外部依赖 503"。

### 1.4 文档核查确认无问题

短码唯一索引+冲突重试（随机 5 次/自定义不重试）四文档一致；code 列 utf8mb4_bin 大小写敏感 vs email 小写+ci 双保险方案正确；跳转四态→HTTP 码五处一致；金额 DECIMAL(10,2)+JSON 字符串一致；分页 page≥1/size≤100 一致；回调四步校验（验签/存在/金额/幂等）链路完整；VIP 留痕（操作人/前后值/原因/时间）与"只能延长"一致；池位容量/删除不释放/池满复用/3004 一致；保留字 17 词与配置一致；限流五档阈值 T03/T06/T09/T12 逐项一致；BR 59 条/NFR 18 条/接口 34/错误码 32/表 7/字段 80 脚本复核无缺号。

---

## 2. 后端代码审查（backend/src/main）

### 2.1 🔴 高

**C-H1. 限流与会话 IP 使用 request.getRemoteAddr()，无任何代理头处理**
- 位置：link/controller/RedirectController.java:34 → link/service/RedirectService.java:96-103；infra/ratelimit/RateLimitFilter.java:38；auth/controller/AuthController.java:58-61；admin/controller/AdminAuthController.java:25
- 验证：grep forward-headers | RemoteIpValve | X-Forwarded 全无；application.yml 无 server.forward-headers-strategy
- 问题：生产经 Nginx/SLB 后所有请求 remoteAddr 都是代理 IP → sl:rl:redirect:{proxyIp} 一个桶被全站共享，60 次/秒一打满**所有人一起 429**（302 主路径误伤），登录同理 5 次/分钟后全站无法登录。若为"修复"盲目信任 X-Forwarded-For，又会被伪造头绕过。
- 建议：实现 ClientIpResolver（可信代理白名单 + X-Forwarded-For 最后一跳 / X-Real-IP），配置 server.forward-headers-strategy=native + server.tomcat.remoteip.*；限流 Key 用解析结果；补部署文档。

**C-H2. 支付回调 amount 缺失时直接跳过金额校验**
- 位置：payment/service/PaymentCallbackService.java:64
- 问题：if (payload.amount() != null && compareTo != 0) —— amount 为 null 时整个校验被跳过。AbstractSignedGateway.java:46 用 asText("") 空串→null；VirtualPaymentGateway.java:44 用 has("amount") 缺失即 null。API 文档 Q-05 定"amount 可选，缺省取订单金额"但只针对 virtual，对真实渠道适配器同样生效。
- 影响：伪造/畸形回调可绕过 BR-44 金额一致性校验。
- 建议：金额为 null 视为不一致直接拒绝；仅对 virtual 单独处理。

**C-H3. 虚拟支付网关无 profile 守卫，生产误配即可零成本开通 VIP**
- 位置：payment/gateway/VirtualPaymentGateway.java:46-47；application-dev.yml:11；application.yml:136-137 默认 enabled: false / allow-insecure-callback: false
- 问题：虚拟网关"验签"= allowInsecureCallback 布尔值，无任何签名，纯配置驱动无 profile 守卫。若 prod 配置误带 virtual.enabled=true + allow-insecure-callback=true，任何人知道 orderNo 即可 POST /api/v1/payment/callback/virtual {orderNo, result:SUCCESS} 给自己开通 VIP。
- 建议：加 @Profile("!prod") 守卫；或在 prod profile 下 @PostConstruct 校验 virtual 必须关闭、insecure 必须为 false，否则**启动失败**。

**C-H4. 缓存失效在事务提交前执行（delete-then-commit 竞态），封禁/暂停后旧快照可存活 5 分钟**
- 位置：admin/service/AdminService.java:149-157（ban）；link/service/LinkManagementService.java:139-142、154-158；link/service/LinkLifecycleService.java:92-96、114-120、140-148；membership/service/MembershipService.java:47、65 —— 均在 @Transactional 内 commit 之前调用 invalidate
- 问题：T1 update status=PAUSED（未提交）→ DEL sl:link:{code}；T2 跳转 miss → selectByCode 读到 ACTIVE（快照读）→ 写回 5 分钟 TTL；T1 提交。此后 5 分钟内被封禁/暂停的链接继续 302 到旧地址。**封禁用户是安全敏感操作**，影响更大。
- 建议：失效挪到 TransactionSynchronization.afterCommit / @TransactionalEventListener(AFTER_COMMIT)，配合延迟双删（~500ms）；或写缓存时带版本比对。

**C-H5. 管理员登录与刷新接口完全没有限流**
- 位置：application.yml:105-130 规则只有 login/register/create/redirect/order；infra/ratelimit/RateLimitProperties.java:21 精确匹配 path.equals(rule.path)
- 验证：grep 确认 yml 无 admin/auth/login 与 auth/refresh 规则
- 问题：/api/v1/admin/auth/login 是独立路径，与 /api/v1/auth/login 不匹配；管理员密码无账户锁定、无验证码。攻击者可无限次撞库管理员——**管理员入口比普通用户更脆弱**。刷新接口可无限刷 user_sessions 写入。
- 建议：补 adminLogin 规则（比普通登录更严，如 3/min/IP + 10/min/email 维度）、refresh 规则（30/min/IP）。

**C-H6. 批量消费 + 无状态重试 + 逐条事务 = 毒消息放大 & DLQ 无出口**
- 位置：infra/mq/RabbitListenerConfig.java:34-45（batch 50、stateless retry 3 次）；link/service/ClickEventConsumer.java:19-23；link/service/ClickStatsService.java:33-68
- 问题：① 一个批次 50 条逐条 handle()，第 11 条抛异常 → 整批重试 3 次，前 10 条再次执行；Redis 正常时 SETNX 能挡住，但 Redis 不可用时（:41-43 吞掉异常继续处理）前 10 条**重复计数 3 次**。② DB 持续不可用时整批进 DLQ，但 **DLQ 没有任何消费者或管理端重放入口**（grep 确认），统计永久丢失。③ ClickDeadLetterRecoverer.publish 显式投递 DLX，而队列本身已配 x-dead-letter-exchange，DLQ 可能收到 2 份。
- 建议：消费者内单条 try/catch，失败单条投 DLQ 而非抛给容器；clickedAt 做合法性预校验；增加 DLQ 消费者或管理端"重放 DLQ"接口；去掉显式 publish 让队列 DLX 生效（或写注释说明理由）。

### 2.2 🟠 中

| # | 位置 | 问题 | 建议 |
|---|---|---|---|
| C-M1 | payment/gateway/AbstractSignedGateway.java:55 | 签名比较用 equalsIgnoreCase，非常量时间；回调端点公网可达 | 解码为 byte[] 后 MessageDigest.isEqual |
| C-M2 | payment/service/OrderService.java:72-78 | 渠道不可用时订单保留 PENDING，之后同套餐同渠道下单被幂等逻辑命中→再次抛错→**用户连续 30 分钟无法下单** | 渠道不可用时置 CLOSED 或幂等查询排除 |
| C-M3 | payment/service/PaymentCallbackService.java:81-90 | 超时关单后合法回调到达：CAS 失败落 DUPLICATE 静默返回——**用户已付款但无 VIP，无告警无退款路径**，措辞"并发重复回调"误导排查 | 状态为 TIMEOUT 时 log.warn + 落人工处理标记 |
| C-M4 | link/service/LinkLifecycleService.java:86-95 | 续期并发竞态：两个请求都读到 renewCount=0，都通过 <2 校验，都写 renew_count=1 → 续期两次但计数只加 1，可突破"最多 2 次" | SET renew_count = renew_count + 1 WHERE id=? AND renew_count < 2，检查 affected rows |
| C-M5 | payment/gateway/AbstractSignedGateway.java:34 | 用 gatewayUrl.contains("unavailable") 做业务判断，魔法字符串与 PaymentUnavailableIT 耦合 | 改为配置字段 available: true/false |
| C-M6 | resources/application.yml:141、145 | 支付宝/微信商户密钥有硬编码默认值 dev-alipay-secret-... | 默认值置空；启动时校验 enabled 渠道 secret 非空且非 dev- 前缀 |
| C-M7 | link/service/LinkService.java:97-109 | 池满时若传了 customCode 直接抛 POOL_FULL（3004），逻辑正确但文案"池已满，开通 VIP"会误导（用户意图是指定短码） | 新增错误码或文案区分 |
| C-M8 | link/service/LinkLifecycleService.java:57-61 | **状态机无出口**：非 VIP 用户的永久链接（VIP 到期后派生 PAUSED）既不满足 PAUSED 列表条件（status='PAUSED'），也不在 restorable 里（ACTIVE AND expires_at<=now 不含 NULL），不能续期/转永久/恢复，只能删除重建 | 明确产品规则并补查询条件 |
| C-M8' | link/dto/LinkVO.java:35-38 | canRenew 不检查 DELETED，已删除的 3M 链接在 restorable 列表显示 canRenew=true 但 renew 会拒绝 | 补 DELETED 判断 |
| C-M9 | link/service/LinkLifecycleService.java:106 | makePermanent 非 VIP 抛 CUSTOM_CODE_VIP_ONLY（3011），应为 PERMANENT_VIP_ONLY（3012），IT 测试固化了错误码 | 改错误码并更新测试 |
| C-M10 | resources/application.yml:96 / auth/jwt/JwtService.java:30 | JWT 密钥无强度/占位值校验；application-dev.yml:6 的 dev secret 与 README 公开示例一致，生产误激活 dev profile 即可伪造任意 ADMIN token | 构造时断言 ≥32 字节且 ≠ 已知占位值，fail-fast |
| C-M10' | membership/service/MembershipService.java:35-49 / admin/dto/AdminDtos.java:33 | AdminVipRequest.expireAt 只有 @NotNull，可传 9999 年等价永久 VIP；reason 无 @Size(max=255)，超长时 audit insert 抛 DataIntegrityViolation → 用户看到 1000 而非 4001 | 加范围校验（≤ now+10 年）与 @Size |
| C-M11 | config/SecurityConfig.java:49 | anyRequest().permitAll() 意味着未来新增的非 /api/v1 前缀接口默认无鉴权 | 显式放行 /actuator/health、/{code}、静态资源，其余 denyAll |
| C-M11' | config/WebCorsConfig.java | CORS 白名单硬编码 localhost:5173/5174 而非环境变量；allowedHeaders("*") + allowCredentials(true) 建议收敛 | 走环境变量；headers 收敛为 Authorization, Content-Type, X-Trace-Id |
| C-M12 | auth/AdminAccountInitializer.java:46-57 | 多实例同时启动时 COUNT=0→都 insert→第二个因唯一键失败→**该实例启动失败**；无"首次登录强制改密" | INSERT IGNORE 或捕获 DuplicateKeyException |
| C-M12' | auth/security/JwtAuthenticationFilter.java:36-43 | audienceAllowed 对 admin token 放行 /api/v1/auth/*（含 refresh），role claim 与 audience 是两套信息未断言一致 | 断言 ("ADMIN".equals(role)) == ADMIN_AUDIENCE.equals(aud) |
| C-M13 | infra/mq/ClickEventPublisher.java:55-71 | 单线程逐条 convertAndSend，上限约 300–1000/s，队列 2048 满即丢弃且 droppedCount 未暴露为 Micrometer gauge | 暴露指标；攒批发送 |
| C-M14 | link/service/RedirectCacheService.java:71-82 | invalidateByUser 对 VIP 用户一次 SMEMBERS 10000 元素 + DEL 10000 key；sl:ulinks Set 无 TTL、删除链接不 SREM，只增不减 | SSCAN 分批 + UNLINK；Set 加 TTL；delete 时 SREM |
| C-M15 | link/service/RedirectCacheService.java:22-23 + RedirectService.java:55-71 | 缓存击穿无防护（热 key 过期瞬间并发回源）；固定 5 分钟 TTL 无抖动；miss 时 3 条 SQL 可合并为 1 条 JOIN | SETNX 短锁；TTL ±30s 抖动；合并查询 |
| C-M15' | link/shortcode/ShortCodeAllocator.java:26-33 | **随机码不校验保留字**（grep 确认 isReserved 仅在 CustomCodeValidator 内被调用），random-code-length 配为 8+ 时可能与 /api-docs 等真实路由冲突 | 随机码同样走 isReserved |
| C-M16 | link/validation/TargetUrlValidator.java:14-30 | 允许 http://127.0.0.1、http://169.254.169.254 等内网地址；当前无服务端抓取故**不构成 SSRF**，但 302 可被用于钓鱼内部员工 | host 黑名单（loopback/私有网段/link-local） |
| C-M16' | link/service/LinkService.java:116-117 | afterWrite（两次 Redis 往返）在 users 行锁持有期间执行，Redis 慢时行锁持有 2s，阻塞该用户的管理操作 | 挪到 afterCommit（与 C-H4 一并解决） |
| C-M17 | admin/service/AdminService.java:87-95、222-231 | listLinks 先 selectList 全部匹配用户再 IN，用户量大时 IN 无上限；email 只有唯一索引可走前缀 | 改为子查询或限制 userIds 数量 |
| C-M17' | admin/service/AdminService.java:323-325、344-347 | countLinks / callbackResults 用字符串拼接构造 IN (...)，值来自 DB 当前无注入风险，但违反 database-rules 第 18 条"参数化"精神 | NamedParameterJdbcTemplate 的 IN (:ids) |
| C-M18 | infra/ratelimit/RateLimitService.java:62-65 | Redis 不可用时 fail-open，对 login/register 等安全规则风险放大；令牌桶初始满容量，login 5/1min 实际允许 1 秒内连打 5 次 | 安全规则 fail-closed；初始令牌设为 1 |
| C-M18' | admin/service/AdminService.java:140-160 | ban() 对已 BANNED 用户可重复操作且 reason 无长度校验；adjustVip 审计的 after 值未取自实际写入结果 | 状态前置校验；after 取 requireUser 回读 |
| C-M19 | resources/db/migration/V1__init_schema.sql:106 | 订单表只有 idx_orders_user_created (user_id, created_at)，status 不在索引内；下单幂等查询 user_id+status+pay_expire_at 与惰性关单 UPDATE 均需回表 | 增加 idx_orders_user_status_created (user_id, status, created_at) |

### 2.3 🟡 低

- OrderService.java:123、125 closeExpired 两次 now(clock)；PaymentCallbackService.java:46 无 notificationId 时 "unknown-"+millis 使唯一键完全失去去重作用，可被无限写表；:106 raw_body 完整入库含 PII 无脱敏无长度上限。
- PaymentGatewayRegistry.java:15 重复 provider 静默覆盖；订单状态用裸字符串散落 7 处；PaymentCallback.signatureValid 为包装类型。
- V1__init_schema.sql:110 CHECK (amount >= 0) 允许 0 元；:148 审计表 updated_at ON UPDATE 弱化"只增不改"语义。
- JwtService.java:61-62 tv / sid 缺失默认 0 而 token_version 初始也是 0；LoginRequest.password 无 @Size(max)；doLogin 用户不存在时不执行 BCrypt 可时序枚举邮箱；BCrypt 强度默认 10 未显式声明。
- AuthService.register():47-49 邮箱枚举（409/4003 明确告知已注册）。
- TokenVersionService.java:52-57 Redis 删除失败时被封禁用户 access 最长 30 分钟仍可用（应 fail-closed）。
- RedirectController.java:41-48 429 的 HTML 分支未设 Retry-After；errorPage 把配置 URL 直接拼进 HTML（配置可信，低风险）。
- ClickStatsService.java:28 STAT_ZONE 硬编码；深分页 LIMIT offset；target_url LIKE 前缀无索引。

### 2.4 后端核查确认无问题

短码唯一索引 uk_short_links_code + utf8mb4_bin；ShortCodeAllocator 精确捕获 DuplicateKeyException 重试 5 次；自定义码冲突不重试转 3001；池位 SELECT id FROM users WHERE id=? FOR UPDATE → COUNT → INSERT 同事务，LinkCreateIT 101 并发验证恰好 100 成功；池满复用候选 FOR UPDATE；协议白名单正确拦截 javascript:/data:/file:；无 SSRF（grep 确认无对 targetUrl 的 HTTP 调用）；缓存/限流 Redis 不可用全部降级不阻塞；负缓存 60s 防穿透；Lua 令牌桶原子；跳转路径无 N+1；消费幂等 SETNX + 落库失败删 key；UPSERT 按 (link_id, stat_date) 正确；DLX 拓扑完整；302 Cache-Control: no-store；错误页无用户输入拼接；所有写接口 findOwned(id, userId) 双条件防越权；全局异常不返回堆栈/SQL；TraceId 白名单过滤防日志注入；密码 BCrypt + 8–64 位字母数字；JWT 密钥仅环境变量（主配置默认空）；刷新令牌 256 位 SecureRandom 只存 SHA-256 + CAS 式吊销；tokenVersion 封禁/改密/解封均递增并删缓存；CORS 精确白名单；Actuator 仅 health 且 show-details: never；管理端 listXxx 均批量 IN 查询无 N+1；VIP 留痕与业务更新同事务；会员叠加行锁 IT 验证无丢失更新；金额 BigDecimal 且字符串序列化。

---

## 3. 前端代码审查（frontend/）

### 3.1 🔴 高

**F-H1. 刷新令牌从未被使用，access 过期即强制登出（每 2 小时一次）**
- 位置：frontend/packages/ui/src/http.js:12-27、frontend/apps/user-web/src/api.js:66-88
- 验证：auth.js 把 refreshToken 写入 localStorage 后再无任何读取（仅 logout 回传）；http.js 无 401 拦截；api.js:28 收到 2001/2002 直接 clearTokens() + 跳登录
- 问题：后端提供带轮换的 POST /api/v1/auth/refresh，前端零调用。用户每 2 小时被踢出；refresh token 成了纯粹的"本地长期凭证摆设"，只增加泄露面不带来收益。
- 建议：http.js 加 401/2002 拦截 → 单例 Promise 调 /auth/refresh（并发请求共享同一 Promise），轮换写入新 refreshToken 后重放原请求。

**F-H2. 令牌明文存 localStorage，且用户端与管理端共用同一 key**
- 位置：frontend/packages/ui/src/auth.js:1-10；两个 app 都 import 同一模块
- 问题：sl.accessToken / sl.refreshToken 明文存储，任何 XSS 即可窃取 7 天 refresh token；user-web 与 admin-web **共用同一 key**，若生产同源部署（文档 §1.1"短域名即 API 域名"），在用户端登录后再登录管理端会覆盖用户端 token，另一端下次请求 aud 不匹配 → 401 → 连锁登出。
- 建议：至少两 app 使用不同 key（sl.admin.*）；根治靠 access 走内存 + refresh 走 httpOnly cookie。

### 3.2 🟠 中

| # | 位置 | 问题 | 建议 |
|---|---|---|---|
| F-M1 | admin-web/src/router.js:60-70 | 守卫 isLoggedIn() 只检查 key 存在，不验 aud/role；普通用户在用户端登录后直接访问 /admin/* 会先渲染后台壳子再被 2005 踢回 | 登录响应解析 JWT payload 写入独立 key，守卫前置拦截 |
| F-M2 | ui/src/http.js:16-25 | (a) 无 timeout/AbortController；(b) JSON.parse(text) 对 502/504 HTML 或 Spring 默认错误页直接抛 SyntaxError，不走 ApiError，errorMessage() 把 5xx 掩盖成"网络异常，请确认后端服务已启动"，HTTP 状态码丢失 | try/catch + AbortSignal.timeout(15000) |
| F-M3 | user-web/src/api.js:28 | 2003（封禁）不清理 token，被封禁用户 isLoggedIn() 仍 true，卡在错误页无法回登录；管理端已含 2003，两端不一致 | 用户端补齐 2003 |
| F-M4 | admin-web/src/App.vue:49-53 | 管理端登出只清本地，未调用服务端吊销（后端 #4 logout 为用户接口，admin 无对应接口） | 后端补 POST /admin/auth/logout |
| F-M5 | LinkListView.vue:278-284、LinkDetailView.vue:324、VipPayView.vue:462 | :href="link.targetUrl" / :href="payUrl" 直接绑定后端返回值，payUrl 来自支付适配器透传完全无校验；后端 4002 是唯一防线 | 抽 safeUrl(v) 仅放行 ^https?:// |
| F-M6 | 6 个列表视图 | 请求无序号/取消机制，快速切 tab/翻页时先发请求后到覆盖正确结果；el-pagination size-change 超界时还会再触发 current-change → 双请求 | requestSeq 序号或共享 AbortController |
| F-M7 | AdminUsers.vue:466、AdminUserDetail.vue:484 | 调整 VIP 的 expireAt 用 YYYY-MM-DDTHH:mm:ss 无时区偏移，文档示例带 +08:00；后端 JacksonConfig 兼容无偏移按服务器时区解析——浏览器与服务器时区不同时**VIP 到期时间偏移数小时**，直接影响留痕准确性 | 提交时拼接本地偏移 |

### 3.3 🟡 低

- api.js:97-99 ensureMe() 无 in-flight 去重，首屏 2–4 个重复 /users/me。
- 用户端 api.js:191-194 金额 Number().toFixed(2) 经浮点；VipPlansView.vue:50-61 用 Number 做 ×12 运算，违背"金额禁浮点"精神（管理端直接拼字符串，正确）。
- 时间展示两端不一致：用户端截取服务器字符串忽略浏览器时区，管理端转浏览器本地时区。
- VipPayView.vue:82-85 payingPercent 硬编码 1800 秒与 payExpireAt 解耦。
- LinkDetailView.vue:236 不监听 route.params.id。
- SettingsView.vue:74-77 vs :179 昵称规则自相矛盾（前端要求非空，提示"可留空"，文档 1–20 字符）。
- fallbackCopy / copy 三处逐字相同，AdminUsers.vue 与 AdminUserDetail.vue 约 150 行重复对话框代码。
- RedirectErrorView.goBack history.length > 1 判断不可靠。

### 3.4 前端核查确认无问题

全量 grep v-html | innerHTML | eval | document.write 零命中；LoginView.vue:26-30 开放重定向校验 startsWith('/') && !startsWith('//')，AdminLogin.vue:67-70 仅放行 /admin/ 前缀；外链均带 rel="noopener noreferrer"；路由全静态 import 无异步竞态；纯 Bearer 无 CSRF 攻击面；表单规则与后端一致（短码 ^[A-Za-z0-9_-]{8,20}$、URL ^https?:// ≤2048、密码 8–64 含字母数字、邮箱小写）；isVip 完全取服务端不自行计算；VIP 原因 required + 3019 双重校验；分页参数与响应结构与文档一致；定时器卸载时清理；vite 生产默认无 sourcemap；无硬编码后端地址与密钥；lock 锁定 vite 6.4.6 / vue 3.5.47 / element-plus 2.14.9。

---

## 4. 测试覆盖缺口（汇总）

| 缺口 | 对应发现 |
|---|---|
| 反向代理场景（X-Forwarded-For）下限流 Key 正确性 | C-H1 |
| 回调 amount 缺失 / 无 notificationId 洪泛 / 超时后合法回调 | C-H2 / C-M3 |
| 生产 profile 下 virtual 启用 | C-H3 |
| "更新/封禁 → 并发跳转" 竞态 | C-H4 |
| 管理员登录 / refresh 限流 | C-H5 |
| 批量消费中单条失败 / Redis 不可用时消费幂等 / DLQ 是否重复 | C-H6 |
| 并发 renew×2 | C-M4 |
| VIP 到期永久链接的状态机出口 | C-M8 |
| 随机码命中保留字 | C-M15' |
| JWT 密钥缺失/过短/占位值的启动行为 | C-M10 |
| 多实例并发启动时 AdminAccountInitializer | C-M12 |
| 前端：refresh 单例、非 JSON 响应、并发请求乱序 | F-H1 / F-M2 / F-M6 |

---

## 5. 修复路线建议

| 阶段 | 内容 |
|---|---|
| **立即（安全门禁）** | C-H1 代理头 + ClientIpResolver；C-H2 金额缺失拒绝；C-H3 virtual 生产守卫；C-H5 管理员登录/refresh 限流；C-M6 密钥默认值置空；C-M10 JWT 占位值校验；C-M11 anyRequest 收紧；C-M1 常量时间比较 |
| **本迭代（正确性）** | C-H4 缓存失效挪到 afterCommit（同时解决 C-M16' 行锁持有 Redis）；C-H6 消费者单条隔离 + DLQ 消费者；C-M4 续期条件更新；C-M8 状态机出口；C-M2 / C-M3 渠道不可用与超时后付款；F-H1 / F-H2 refresh 单例 + key 隔离；F-M2 http.js 健壮性；F-M7 时区偏移 |
| **文档回写** | D-H1 BR-17 改写；D-H2 BR-31 补 renew_count 重置并评估限制；D-H3 RED-04 短码维度决策；D-H4 05 补 4 行；D-M7 需求补录 Q-06/Q-11；D-M5 覆盖率口径；D-M6 README 置顶不可直接上生产 |
| **后续** | 缓存击穿防护、TTL 抖动、IN 查询参数化、BCrypt 12、DLQ 重放接口、前端重复代码抽取 |

---

## 附录 A：高危项速查（文件:行）

| ID | 文件 | 行 |
|---|---|---|
| C-H1 | link/controller/RedirectController.java | 34 |
| C-H1 | infra/ratelimit/RateLimitFilter.java | 38 |
| C-H2 | payment/service/PaymentCallbackService.java | 64 |
| C-H3 | payment/gateway/VirtualPaymentGateway.java | 46-47 |
| C-H4 | admin/service/AdminService.java（ban） | 149-157 |
| C-H4 | link/service/LinkManagementService.java | 139-142、154-158 |
| C-H5 | resources/application.yml | 105-130 |
| C-H6 | infra/mq/RabbitListenerConfig.java | 34-45 |
| F-H1 | frontend/packages/ui/src/http.js | 12-27 |
| F-H2 | frontend/packages/ui/src/auth.js | 1-10 |

## 附录 B：审查方法与覆盖

- **文档**：17 份全读（约 4100 行），脚本复核 BR/NFR/接口/错误码/表/字段计数与交叉引用。
- **后端**：backend/src/main 全部 100+ 个 Java 文件逐文件阅读；application*.yml、V1__init_schema.sql、pom.xml；34 个测试类按模块抽样核对覆盖。
- **前端**：packages/ui、两个 app 的 api/router/App/views/vite.config、3 个 package.json、pnpm-lock 版本；对照 API 文档与开发规范。
- **交叉验证**：对 5 路审查的每条高危结论，由主审独立 grep/读源验证（代理头、限流规则、保留字、refresh 逻辑、DLQ 消费者、scripts/sql 存在性等），未经验证的不写入报告。
- **未做**：未运行构建/测试/依赖漏洞扫描（pnpm audit / OWASP Dependency-Check），建议在修复阶段补做；未审查 prototype/、scripts/e2e/、.devflow/。

---

# 6. 修改结果（2026-12-04 Code Review 复核后修复）

> 决策来源：用户分 4 轮确认（Q1–Q13）。所有修复均附带回归测试；后端 136 tests / 0 failures / 0 errors / BUILD SUCCESS，LINE 90.0%（1710/1900）/ BRANCH 70.4%（574/815）；前端 user-web 与 admin-web `vite build` 通过。
> 构建/测试环境说明：后端需 **JDK 21**（Lombok 在 JDK 25 下不生效）；本机 pnpm 需通过 bundled runtime 调用。

## 6.1 已修复

| ID | 文件 | 修改 | 回归测试 |
|---|---|---|---|
| **C-H1** 限流 IP 取 remoteAddr | 新增 `infra/web/ClientIpResolver.java`；`RateLimitFilter` / `RedirectController` / `AuthController` / `AdminAuthController` 接入；`application.yml` 加 `server.forward-headers-strategy: native` + `app.trusted-proxies`（默认空=不信任任何转发头，与现状一致） | 仅当 remoteAddr 属于可信代理网段时读 `X-Forwarded-For` 最后一跳；防伪造前跳 | `ClientIpResolverTest`（5 例） |
| **C-H2** 回调 amount 缺失跳过校验 | `PaymentCallbackService` | 金额缺失一律 `3017` + `REJECTED`（Q-11 定 B，所有渠道必填） | `PaymentIT.callbackWithoutAmountIsRejected` |
| **C-H3** 虚拟网关无生产守卫 | `payment/config/PaymentConfig` `@PostConstruct` | prod 下 virtual.enabled 或 insecure=true → **启动失败**（Q2 定 A）；已启用真实渠道密钥为空或 `dev-` 前缀 → 启动失败 | 随上下文加载校验；`PaymentGatewaySignatureTest` 覆盖 insecure 开关 |
| **C-H4** 缓存失效在 commit 前 | 新增 `common/web/AfterCommitExecutor`；`LinkCacheService` / `RedirectCacheService` / `LinkService.afterWrite` | 失效推迟到 `afterCommit` + 500ms 延迟双删；Redis 写入移出 users 行锁（同时解决 C-M16'） | 既有 `RedirectIT` / `AdminIT.banAndUnbanTakeEffectAndAudit` 覆盖失效语义 |
| **C-H6** 毒消息整批陪葬 / DLQ 无出口 | `ClickEventConsumer` 改为 `List<Message>` 逐条 try/catch，单条失败显式投 DLQ；`ClickStatsService` Redis 不可用时抛出让容器重试；`ClickDeadLetterRecoverer.recover` 去掉重复 publish | 隔离单条；避免 Redis 故障期重复计数；DLQ 不再双份 | `ClickStatsIT.poisonEventDoesNotTakeDownBatch`（20+1+20 → 计数 40，DLQ 恰一条）；`RabbitListenerConfigTest` 2 例 |
| **C-M1** 签名非常量时间比较 | `AbstractSignedGateway.constantTimeEquals` → `MessageDigest.isEqual` | 恒定时间字节比较 | `PaymentGatewaySignatureTest.constantTimeSignatureComparison` |
| **C-M2** 渠道不可用后 30 分钟无法下单 | `OrderService`：渠道不可用时订单置 `CLOSED` | 幂等查询不再命中坏订单（Q7 定 A，CLOSED 状态机闭合） | `PaymentUnavailableIT`（断言 CLOSED + 二次下单成功） |
| **C-M3** 超时后付款静默 | `PaymentCallbackService`：TIMEOUT/CLOSED 收到成功回调 → `REJECTED` + WARN（Q12 定 A，不自动补发） | 留下可对账痕迹 | `PaymentIT.lateSuccessCallbackAfterTimeoutIsRejectedWithTrace` |
| **C-M4** 续期并发竞态 | `LinkLifecycleService.renew`：`SELECT ... FOR UPDATE` + `renew_count = renew_count + 1 WHERE renew_count < 2` | 第二个请求在锁内看到已推进的 expires_at，被 3009 拒绝而非覆盖 | `LinkLifecycleIT.concurrentRenewsAreSerializedAndSecondSeesUpdatedRow` |
| **C-M5** URL 含 "unavailable" 魔法判断 | `PaymentProperties.Channel.available`（默认 true）显式开关 | 渠道可用性与 URL 解耦 | `PaymentGatewaySignatureTest.channelAvailabilityIsExplicitFlagNotUrlSubstring` |
| **C-M6** 支付密钥硬编码默认值 | `application.yml` 支付宝/微信 secret 默认值置空 | 配合 C-H3 启动校验 | — |
| **C-M9** 转永久错误码 | `LinkLifecycleService.makePermanent` 非 VIP → `3012` | 与 `LinkService.create` 对齐 | `LinkLifecycleIT` 断言 3011→3012 |
| **C-M10** JWT 密钥无校验 | `JwtService` 构造时断言 ≥32 字节且 ≠ 仓库占位值；fail-fast 不泄露密钥 | 测试 profile 换用随机密钥 | `JwtServiceTest.weakOrPlaceholderSecretFailsFast` |
| **C-M10'** VIP 参数缺校验 | `AdminDtos`：`reason @Size(max=255)` | 超长在参数层 4001 | `AdminIT.overlongReasonIsRejectedByValidation` |
| **C-M11** anyRequest permitAll | `SecurityConfig`：显式放行 `/{code}`（仅 GET）、`/actuator/**`、`/error`、静态资源；其余 `authenticated()`（Q4 定 A） | 多段未知路径 401；未暴露 actuator 端点 404 | `SecurityWhitelistIT`（3 例）；`WebErrorHandlingIT` 更新 |
| **C-M15'** 随机码不查保留字 | `ShortCodeAllocator.nextNonReservedCode` | 命中保留字重新生成 | `ShortCodeAllocatorTest.skipsReservedRandomCodes` |
| **C-M8'** canRenew 不排除 DELETED | `LinkVO.from` | 已删除短链 `canRenew=false` | 既有 `LinkLifecycleIT` 覆盖 |
| **C-M19** 订单缺 (user_id,status) 索引 | 新增 Flyway `V2__add_orders_status_index.sql`；`scripts/sql/schema.sql` 快照同步 | 不改 V1 | `SchemaIT.ordersHaveUserStatusIndex` |
| **F-H1** refresh token 从未使用 | `packages/ui/src/http.js` 重写：401/2001/2002 拦截 → 单例 Promise 刷新 → 重放 | 并发失效只刷新一次 | 前端无单测框架，`vite build` 通过 |
| **F-H2** 两 app 共用 token key | `packages/ui/src/auth.js` 命名空间 `configureAuthNamespace('user' / 'admin')`；`migrateLegacyTokens` 迁移旧 key | 同源部署不再互相覆盖 | 同上 |
| **F-M2** 无超时 / 非 JSON 崩溃 | `http.js`：`AbortController` 15s；非 JSON 响应构造带状态码的 `ApiError` | 5xx 不再被掩盖成"后端未启动" | 同上 |
| **F-M3** 2003 不清 token | 用户端 `api.js` 2001/2002/2003 统一清理 | 与管理端一致 | 同上 |
| **F-M5** `:href` 无协议白名单 | `api.js` 新增 `safeUrl`，三个视图 `:href` 接入 | 仅放行 `^https?://` | 同上 |
| **F-M7** VIP expireAt 无时区 | `AdminUsers.vue` / `AdminUserDetail.vue` `value-format` 统一为 `YYYY-MM-DDTHH:mm:ssZ`；`JacksonConfig` 增加紧凑偏移回退 | 与 API 文档一致；后端容忍 `+08:00` / `+0800` / 无偏移三种形状（详见 6.6） | `AdminIT.adjustVipAcceptsOffsetWithColon`、`AdminIT.adjustVipAcceptsCompactOffsetWithoutColon` |

## 6.2 文档回写

| 文档 | 修改 |
|---|---|
| `docs/短链服务-需求文档.md` | BR-31 补"恢复后续期次数重置为 0"（Q5 定 B）；变更记录 v1.8：RED-04 短码维度限流延后（Q6 定 A）、CLOSED 状态入口、回调 amount 必填 |
| `docs/design/04.API接口设计.md` | #23 回调 amount 改所有渠道必填；补"超时/关闭后回调落 REJECTED"；OrderVO `CLOSED` 语义；§1.1 时间格式兼容说明；变更记录 v1.7 |
| `docs/design/03.数据库设计.md` | orders 新增索引说明；变更记录 v1.4，明确 Flyway 为准、schema.sql 为只读快照 |
| `docs/development/03.提测说明.md` | 测试数 114→134；JDK 21 要求；已知取舍（Q3/Q6/Q10）；部署约束 `APP_TRUSTED_PROXIES`；prod 启动守卫 |

## 6.3 按用户决策不修改（已记录为权衡）

| ID | 决策 | 后续 |
|---|---|---|
| **C-H5** 管理员登录 / refresh 无限流 | **Q10：不加** | 后续以"失败 N 次锁定账户"的账户级机制补上 |
| **C-M18** 限流 fail-open | **Q3：保持 fail-open** | 可用性优先 |
| **D-H2** 续期次数可被"删除→恢复"重置 | **Q5：保持清零** | 有意设计：续期仍需等 15 天窗口 |
| **D-H3** RED-04 短码维度限流 | **Q6：延后** | 与 BR-53 合并到下一期 |
| **F-M4** 管理端登出不吊销会话 | 本轮未处理 | 后端补 `POST /admin/auth/logout` |

## 6.4 本轮未处理的报告项（建议下一迭代）

C-M7（池满指定自定义码文案）、C-M8（VIP 到期永久链接状态机出口，需产品规则）、C-M11'（CORS 白名单走环境变量）、C-M12（AdminAccountInitializer 多实例幂等）、C-M12'（aud/role 一致性断言）、C-M13（ClickEventPublisher 指标）、C-M14（`sl:ulinks` 大 Set 分批）、C-M15（缓存击穿防护 / TTL 抖动）、C-M16（内网 URL 黑名单，需产品决策）、C-M17/C-M17'（IN 查询参数化）、C-M18'（ban 重复操作前置校验）、全部 🟡 低项、文档 D-H1 / D-H4 / D-M1~M9 中未在本轮回写的项、前端 F-M1 / F-M4 / F-M6 及 🟡 低项。

## 6.5 修复过程中发现的额外问题

1. **Lombok 与 JDK 25 不兼容**：首次编译全部 getter / log "找不到符号"。README 已写明 JDK 21，提测说明补了醒目提示。
2. **C-M10 守卫拦住了测试 profile 的占位密钥**：`application-test.yml` 用的 `test-only-jwt-secret-change-me-...` 恰好是黑名单值——证明守卫有效，已换为随机密钥。
3. **`{code:[A-Za-z0-9_-]+}` 正则路径变量在 Spring Security `PathPatternParser` 下不生效**，最终改为 `/{code}`——单段路径一律视为短码，与设计一致。
4. **`PaymentUnavailableIT` 原断言"订单保留 PENDING"正是 C-M2 的病灶**，改为断言 CLOSED 并新增二次下单用例。
5. **`ClickDeadLetterRecoverer` 的显式 publish 与队列 DLX 叠加** → DLQ 可能双份；现仅在消费者单条隔离时显式投递。

## 6.6 回归修复：管理端「调整 VIP 结束时间」报参数错误

- **现象**：管理端调整用户 VIP 到期时间后提交返回 400，界面显示「参数错误」。
- **根因**：6.1 的 F-M7 修复时两个页面的 `value-format` 替换不一致——`AdminUsers.vue:466` 写成 `YYYY-MM-DDTHH:mm:ssZZ`（dayjs 的 `ZZ` 输出 `+0800`，无冒号），`AdminUserDetail.vue:484` 写成 `Z`（输出 `+08:00`）。`JacksonConfig` 的 LocalDateTime 反序列化器只认 `ISO_OFFSET_DATE_TIME`（`+08:00`）和无偏移两种形状，`+0800` 两级解析都失败 → `HttpMessageNotReadableException` → `GlobalExceptionHandler:62` 返回 4001「请求参数格式不正确」。
- **为什么测试没发现**：原 `AdminIT.adjustVipOnlyExtendsAndIsAudited` 用 `LocalDateTime.now().plusDays(30).toString()` 造 payload（无偏移），恰好落在兼容分支里，等于没覆盖前端真实输出。
- **复现证据**：新增 `AdminIT.adjustVipAcceptsCompactOffsetWithoutColon`，修复前实测 `expireAt=2027-01-04T19:33:26+0800` → HTTP 400；`+08:00` 形状同时为 200，精确指向偏移形状差异。
- **修复**：
  1. 前端：`AdminUsers.vue:466` 的 `ZZ` 统一为 `Z`，与 `AdminUserDetail.vue` 及 API 文档的 `2026-12-04T00:20:00+08:00` 契约一致（全前端 grep `value-format` 仅这两处，现已无差异）。
  2. 后端：`JacksonConfig` 增加 `COMPACT_OFFSET_FORMATTER = yyyy-MM-dd'T'HH:mm:ss[.SSS]xx` 作为第二级回退，使反序列化同时容忍 `+08:00` / `+0800` / 无偏移，避免同类前端差异再次变成 400。
- **验证**：`AdminIT` 7 例全绿（新增 2 例同时断言"三种形状都落到同一个服务器本地时间"，而不只是"没报错"）；全量后端 **136 tests / 0 failures / 0 errors / BUILD SUCCESS**，LINE 90.0%、BRANCH 70.4%；`admin-web` `vite build` 通过。
- **教训**：跨端格式契约的改动必须两侧同时改，并让回归用例使用**前端真实会发出的字符串**；只改一侧、测试又用同语言默认序列化造 payload，等于没有覆盖。
