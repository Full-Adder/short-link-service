# 短链服务（Short Link Service）

Java 21 / Spring Boot 3.5 + MyBatis-Plus + MySQL 8.4 + Redis + RabbitMQ 的后端，以及 Vue3 用户端 / 管理端。

## 目录

- backend/：单模块 Maven 后端（auth / link / membership / payment / admin / infra）
- frontend/：pnpm workspace；packages/ui 共享令牌与请求封装；apps/user-web、apps/admin-web
- docs/：需求、设计、开发任务与提测说明
- scripts/sql/schema.sql：7 张表 / 80 字段基线（与 Flyway V1 一致）
- scripts/e2e/：HTTP 与 Playwright 浏览器 E2E

## 快速开始

后端（dev profile 打开虚拟支付）：

    export JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home
    export APP_ADMIN_EMAIL=admin@short.example.com
    export APP_ADMIN_PASSWORD='AdminPass123!'
    # JWT 密钥必须自行生成（≥32 字节）；仓库内的开发占位值会被启动校验直接拒绝
    export APP_JWT_SECRET="$(openssl rand -base64 48)"
    cd backend
    mvn -Dmaven.repo.local=../.m2repo package -DskipTests
    java -jar target/short-link-service-0.1.0-SNAPSHOT.jar --spring.profiles.active=dev

前端：

    cd frontend
    npx --yes pnpm@9.15.0 install
    npx pnpm --filter user-web dev      # http://localhost:5173
    npx pnpm --filter admin-web dev     # http://localhost:5174

生产默认关闭虚拟渠道与 JWT 默认密钥；必须注入 APP_JWT_SECRET，并按需启用 payment.channels.*。

## 测试与 E2E

    cd backend && mvn test                       # 136 tests，JaCoCo LINE 90.0% / BRANCH 70.4%，LINE>=80% 门禁
    cd frontend && npx pnpm -r build             # 双端 Vite 构建

    # HTTP 关键路径 + 四条回归链（需后端与管理员账号）
    E2E_ADMIN_EMAIL=... E2E_ADMIN_PASSWORD=... node scripts/e2e/api-flow.mjs

    # 浏览器（Playwright + 本机 Chrome）
    PLAYWRIGHT_MODULE=<playwright 模块路径> node scripts/e2e/browser-flow.mjs

## 文档

- docs/短链服务-需求文档.md
- docs/design/01–05（模块、架构、数据库、API、评审）
- docs/development/01.任务拆分与开发顺序.md（T01–T16 完成状态）
- docs/development/03.提测说明.md（启动、环境变量、Flyway、已知限制、回滚）

## 已知限制

- alipay / wechat 为沙箱仿真适配器（HMAC 验签 + QR 参数），真实 SDK 待 B3/B9 凭据后替换。
- 410/404/429 默认空体；浏览器 Accept: text/html 时返回极简 HTML 并跳转前端错误页。
- 管理端退出仅清本地 token；未接服务端 refresh 会话吊销。
