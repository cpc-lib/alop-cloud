# DDD Package Guide

每个 `*-server` 保持四层结构：

```text
interfaces/      # REST 控制器、内部 mTLS 端点、MQ Consumer、HMAC Webhook
application/     # Use Case、事务边界、乐观 CAS 协调、Saga
domain/          # 领域模型、状态机、仓储接口
infrastructure/  # JDBC 仓储、Outbox/Inbox、MQ、Spring @Configuration 装配
```

## 分层与装配约定

- `domain` 禁止依赖 Spring MVC / MyBatis / Redis / RabbitMQ / Flowable / MinIO。
- `application` 负责用例编排、本地事务边界与乐观锁重试/冲突语义。
- `infrastructure` 负责数据库、MQ、加解密、第三方 Provider 适配与显式 `@Configuration` Bean 装配。
- 下游服务默认启用 `alop-spring-boot-starter-security`（`DownstreamTenantJwtFilter`，默认保护 `/api/`）与 `alop-spring-boot-starter-datascope`（`@RequirePermission` + 5 种 DataScope 行级过滤）。
- 被其他 Maven 模块测试依赖的 `*-server`（`tenant`、`iam`、`reservation`、`agreement`、`billing`、`payment`）必须配置 `<classifier>exec</classifier>`，避免 `repackage` 覆盖主 JAR 导致 Reactor 下游测试编译失败。
