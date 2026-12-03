# 后端（backend）

Spring Boot 3.5.6 / Java 21 / MyBatis-Plus 3.5.12 / MySQL 8.4 / Redis 8 / RabbitMQ（T09 起）。

## 前置依赖（T02 起）

- MySQL：库 `shortlink`（开发）与 `shortlink_test`（集成测试），Flyway 启动时自动建表。
- Redis：测试 profile 使用 db 15（`application-test.yml`）。
- 环境变量：`DB_URL` / `DB_USERNAME` / `DB_PASSWORD`、`REDIS_HOST` / `REDIS_PORT`、`APP_ADMIN_EMAIL` / `APP_ADMIN_PASSWORD`（预置管理员，D-02）。
- 沙箱内可用工作区实例：`.local/mysql-data`（3306）、`.local/redis`（6379），不依赖 brew services。

## 构建与测试

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home
mvn test          # 单测 + 集成测试（*IT 也在此命令执行，需要 MySQL + Redis 已启动）
mvn package       # 产出 target/short-link-service-0.1.0-SNAPSHOT.jar
```

- 测试 profile：`src/test/resources/application-test.yml`，库 `shortlink_test`、Redis db 15。
- 覆盖率门槛：`jacoco:check` 随 `mvn test` 执行（LINE ≥ 80%）。
- 沙箱环境（`~/.m2` 不可写）追加 `-Dmaven.repo.local=<仓库根>/.m2repo`。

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

## 约定（详见 docs/development/01.任务拆分与开发顺序.md §3）

- 统一响应：`{code,message,data,traceId}`，成功 `code=0`；错误码见 `common/error/ErrorCode`。
- 每个请求带 `X-Trace-Id`（响应头与响应体一致），日志 pattern 已接入 MDC。
- 时间：对外 ISO 8601 带 `+08:00`；业务代码统一注入 `Clock`，禁止 `now()`。
- 金额：`BigDecimal` + `DECIMAL(10,2)`，JSON 输出字符串。
