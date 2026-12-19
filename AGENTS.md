# AGENTS.md — ALOP Cloud V7.0 Agent & Development Guide

> 业务真源位于冻结基线 `spec/alop-v7.0/`（禁止修改）。本文件汇总仓内 AI 编码红线、强制工程/安全规范与 DDD 四层包结构约定（原 `docs/development/AI-CODING-RULES.md` 与 `docs/development/DDD-PACKAGE-GUIDE.md` 已合并至此）。

## 编码前检查清单

每个 Task 生成或修改代码前：

1. 阅读 `spec/alop-v7.0/00-master/MASTER-SPEC-V7.0.md` 与对应 Domain SPEC。
2. 阅读相关 DDL / OpenAPI / Event Schema / State Machine。
3. 核对改动边界并输出 SPEC 实现映射后再编码。

## 禁止事项（业务与架构红线）

- 修改冻结基线 `spec/alop-v7.0/`（提交前校验 `git diff --exit-code -- spec/alop-v7.0/` 退出码为 `0`）。
- 自行新增 Bounded Context 或跨服务直接读/写他域数据库。
- 合并 `Bill` 与 `Receivable`，或由 Payment 直接修改 `Bill` 状态。
- 用 Redis 作为房源排期/库存真相，或直接 `UPDATE` 已签合同快照。
- 对 `UNKNOWN` 状态的资金操作执行盲目重试。
- 使用 `SELECT ... FOR UPDATE` 或 `LOCK IN SHARE MODE`（统一使用乐观锁 `version` / 条件 CAS / Claim Token 租约）。
- 提交真实秘钥、密码或生产证书（配置模板统一使用 `CHANGE_ME` 占位）。

## 仓内强制工程与安全规范

- **租户与鉴权**：`TenantContext` 仅来自 `DownstreamTenantJwtFilter`（默认覆盖 `/api/`）或已验签 Bearer Token，严禁回退信任 `X-Tenant-Id` / `X-User-Id` 等客户端请求头。
- **公开路径与回调**：`public-paths` 必须是无通配符的精确路径（由 `*ApplicationYamlPolicyTest` 守护）；外部回调必须校验原始报文 HMAC-SHA256 `X-Callback-Signature`（fail-closed `503`/`403`），严禁信任请求体 `signatureValid`。
- **同租户归属隔离**：`/api/app/v1/**` 涉及客户/收件人归属的查询与写入统一按 `actor.userId()` 过滤，忽略请求体 `customerId`。
- **Spring MVC 参数显式命名**：统一显式指定 `@PathVariable("name")` 与 `@RequestParam("name")`。
- **前端导入别名**：`alop-admin-web` 与 `alop-miniapp` 禁止跨目录 `./`、`../` 相对导入，统一使用 `@/`。
- **数据库驱动与打包**：新增 JDBC 服务须同时声明 `com.mysql:mysql-connector-j`（`runtime`）；若被其他 Maven 模块测试编译引用，须为 `spring-boot-maven-plugin` 配置 `<classifier>exec</classifier>`。

## DDD 四层包结构与装配约定

每个 `*-server` 保持四层结构：

```text
interfaces/      # REST 控制器、内部 mTLS 端点、MQ Consumer、HMAC Webhook
application/     # Use Case、事务边界、乐观 CAS 协调、Saga
domain/          # 领域模型、状态机、仓储接口
infrastructure/  # JDBC 仓储、Outbox/Inbox、MQ、Spring @Configuration 装配
```

- `domain` 禁止依赖 Spring MVC / MyBatis / Redis / RabbitMQ / Flowable / MinIO。
- `application` 负责用例编排、本地事务边界与乐观锁重试/冲突语义。
- `infrastructure` 负责数据库、MQ、加解密、第三方 Provider 适配与显式 `@Configuration` Bean 装配。
- 下游服务默认启用 `alop-spring-boot-starter-security`（`DownstreamTenantJwtFilter`，默认保护 `/api/`）与 `alop-spring-boot-starter-datascope`（`@RequirePermission` + 5 种 DataScope 行级过滤）。
- 被其他 Maven 模块测试依赖的 `*-server`（`tenant`、`iam`、`reservation`、`agreement`、`billing`、`payment`）必须配置 `<classifier>exec</classifier>`，避免 `repackage` 覆盖主 JAR 导致 Reactor 下游测试编译失败。

## 关键文档入口

- [docs/README.md](docs/README.md) — 文档总导航
- [docs/architecture/README.md](docs/architecture/README.md) — 统一架构总览（22 服务矩阵、安全/一致性、ADR-002）
- [docs/development/implementation/README.md](docs/development/implementation/README.md) — OpenAPI 156/156 覆盖审计与各阶段实现报告
- [docs/operations/RUNBOOK-LOCAL-AND-K8S.md](docs/operations/RUNBOOK-LOCAL-AND-K8S.md) — 构建、测试、Docker IT/E2E 与 K8s 部署手册
- [docs/project-management/PROGRESS.md](docs/project-management/PROGRESS.md) — 当前真实进度唯一台账
