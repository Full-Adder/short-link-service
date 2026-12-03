# 后端（backend）

Spring Boot 3.5.6 / Java 21 / MyBatis-Plus（T02 起）/ MySQL / Redis / RabbitMQ。

## 构建与测试

```bash
export JAVA_HOME=/Library/Java/JavaVirtualMachines/jdk-21.jdk/Contents/Home
mvn test          # 单测 + 集成测试（*IT 也在此命令执行）
mvn package       # 产出 target/short-link-service-0.1.0-SNAPSHOT.jar
```

沙箱环境（`~/.m2` 不可写）追加 `-Dmaven.repo.local=<仓库根>/.m2repo`。

## 运行

```bash
java -jar target/short-link-service-0.1.0-SNAPSHOT.jar
curl http://localhost:8080/actuator/health     # {"status":"UP",...}
```

只暴露 `health` 端点；`/actuator/env` 等一律 404。

## 约定（详见 docs/development/01.任务拆分与开发顺序.md §3）

- 统一响应：`{code,message,data,traceId}`，成功 `code=0`；错误码见 `common/error/ErrorCode`。
- 每个请求带 `X-Trace-Id`（响应头与响应体一致），日志 pattern 已接入 MDC。
- 时间：对外 ISO 8601 带 `+08:00`；业务代码统一注入 `Clock`，禁止 `now()`。
- 金额：`BigDecimal` + `DECIMAL(10,2)`，JSON 输出字符串。
