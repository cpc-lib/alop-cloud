# AGENTS.md — ALOP Cloud V7.0 Agent & Development Guide

> 业务真源位于冻结基线 `spec/alop-v7.0/`（禁止修改）。本文件汇总仓内 AI 编码红线、强制工程/安全规范、DDD 四层包结构约定与本地联调/测试/K8s 部署手册（原 `docs/development/AI-CODING-RULES.md`、`docs/development/DDD-PACKAGE-GUIDE.md` 与 `docs/operations/RUNBOOK-LOCAL-AND-K8S.md` 已合并至此）。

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
- 在 MyBatis Mapper 层或 Controller 层入参/返回值中使用 `Map`（`Map<String, Object>`、`LinkedHashMap` 等无类型容器）。
- 提交真实秘钥、密码或生产证书（配置模板统一使用 `CHANGE_ME` 占位）。

## 仓内强制工程与安全规范

- **租户与鉴权**：`TenantContext` 仅来自 `DownstreamTenantJwtFilter`（默认覆盖 `/api/`）或已验签 Bearer Token，严禁回退信任 `X-Tenant-Id` / `X-User-Id` 等客户端请求头。
- **内部服务区（`/internal/**`）**：由 `InternalZoneGuardFilter` 守护，默认不启用；按服务设置 `alop.security.internal.enabled=true` 后必须至少配置 `token`（≥32 字符、禁止 `CHANGE_ME`）或 `require-mtls=true` + `allowed-caller-identities`，否则启动即失败。`alop.security.internal.token` 未配置时自动复用 `alop.internal.auth-token`（与各内部客户端共用一个秘钥）。启用后强制唯一正整数 `X-Tenant-Id`，缺失/畸形返回 `403 INTERNAL_TENANT_REQUIRED`，并把 `X-Internal-Token` 从下游请求中剥离。除 `alop-gateway`（WebFlux 响应式栈，不适用 Servlet 过滤器）外的全部 21 个服务的 `application.yml` 均已内置开关，通过 `ALOP_INTERNAL_ZONE_ENABLED=true` + `ALOP_INTERNAL_AUTH_TOKEN` 开启（默认关闭）。对 `alop-iam` / `alop-tenant` 开启前需注意跨租户/平台级端点：gateway 的 membership/admission verify 已同时发送 `X-Tenant-Id`（取自已验签的所选租户），其余按设计无单一租户头的端点通过 `alop.security.internal.tenant-header-exempt-paths`（精确路径）与 `tenant-header-exempt-path-prefixes`（必须以 `/` 结尾的前缀）登记豁免；豁免**仅放宽 `X-Tenant-Id` 校验，`X-Internal-Token`/mTLS 认证照常强制**，豁免项必须是 `/internal/` 下的规范路径（禁通配符、`..`、`%`、`//`），配置非法启动即失败。当前登记：iam 的 `/internal/iam/v1/platform/authorize`；tenant 的 `/internal/tenant/v1/directory/batch-query`、`/internal/tenant/v1/support-sessions` 及其 `/{id}/revoke` 子路径。
- **内部调用失败语义**：内部 HTTP 客户端仅在 `404` 返回空；`401/403` 抛 `INTERNAL_AUTH_FAILED`，传输/协议错误抛 `DEPENDENCY_UNAVAILABLE`，不得把鉴权失败伪装成「对象不存在」。
- **公开路径与回调**：`public-paths` 必须是无通配符的精确路径（由 `*ApplicationYamlPolicyTest` 守护）；外部回调必须校验原始报文 HMAC-SHA256 `X-Callback-Signature`（fail-closed `503`/`403`），严禁信任请求体 `signatureValid`。
- **同租户归属隔离**：`/api/app/v1/**` 涉及客户/收件人归属的查询与写入统一按 `actor.userId()` 过滤，忽略请求体 `customerId`。
- **Spring MVC 参数显式命名**：统一显式指定 `@PathVariable("name")` 与 `@RequestParam("name")`。
- **前端导入别名**：`alop-admin-web` 与 `alop-miniapp` 禁止跨目录 `./`、`../` 相对导入，统一使用 `@/`。
- **持久化层技术**：统一使用 MyBatis-Plus + XML Mapper（`alop-spring-boot-starter-mybatis`），SQL 统一编写在 `src/main/resources/mapper/*.xml` 映射文件中。
- **禁用无类型 `Map`（Mapper 与 Controller 强类型约定）**：
  - **Mapper 层**：禁止在 `*Mapper.java` 返回值与 `mapper/*.xml` 的 `resultType` 中使用 `Map`（如 `Map<String, Object>`、`java.util.LinkedHashMap` 等）；统一在 `infrastructure/persistence/entity/` 下定义强类型 Entity / `*RowEntity` 并使用显式 `<resultMap>` 映射（避开与已有领域 Entity 重名）。
  - **Controller 层**：禁止在 REST Controller 的请求体（`@RequestBody`）与响应体（返回值 / `ResponseEntity<...>`）中使用 `Map`；统一使用强类型 Request DTO / Response VO（Java `record` 或 POJO，可配合统一响应信封 `ApiResponse<T>`）。
- **数据库驱动与打包**：新增 JDBC 服务须同时声明 `com.mysql:mysql-connector-j`（`runtime`）；若被其他 Maven 模块测试编译引用，须为 `spring-boot-maven-plugin` 配置 `<classifier>exec</classifier>`。

## DDD 四层包结构与装配约定

每个 `*-server` 保持四层结构：

```text
interfaces/      # REST 控制器、内部 mTLS 端点、MQ Consumer、HMAC Webhook
application/     # Use Case、事务边界、乐观 CAS 协调、Saga
domain/          # 领域模型、状态机、仓储接口
infrastructure/  # MyBatis-Plus + XML 仓储、Outbox/Inbox、MQ、Spring @Configuration 装配
```

- `domain` 禁止依赖 Spring MVC / MyBatis / Redis / RabbitMQ / Flowable / MinIO。
- `application` 负责用例编排、本地事务边界与乐观锁重试/冲突语义。
- `infrastructure` 负责数据库、MQ、加解密、第三方 Provider 适配与显式 `@Configuration` Bean 装配。
- 下游服务默认启用 `alop-spring-boot-starter-security`（`DownstreamTenantJwtFilter`，默认保护 `/api/`）与 `alop-spring-boot-starter-datascope`（`@RequirePermission` + 5 种 DataScope 行级过滤）。
- 被其他 Maven 模块测试依赖的 `*-server`（`tenant`、`iam`、`reservation`、`agreement`、`billing`、`payment`）必须配置 `<classifier>exec</classifier>`，避免 `repackage` 覆盖主 JAR 导致 Reactor 下游测试编译失败。

## 本地联调、测试与 K8s 部署手册

> 所有命令均为当前仓库已验证入口；在 Windows PowerShell 5.1 下请使用 `;` 分隔命令（勿用 `&&`）。

### 1. 后端构建与单元测试

```powershell
# 全仓 85 模块单元测试（无需 Docker，当前基线 435/435 PASS）
mvn -f backend/pom.xml test -B

# 全仓 85 模块打包并生成 22/22 可执行 Fat JAR
mvn -f backend/pom.xml package -DskipTests -B
```

注意：`alop-tenant-server`、`alop-iam-server`、`alop-reservation-server`、`alop-agreement-server`、`alop-billing-server`、`alop-payment-server` 配置了 `<classifier>exec</classifier>`，以便其他模块（如 `alop-test-support`、`alop-finance-server`）在 Maven Reactor 中编译测试类时引用普通 JAR，可执行 JAR 后缀为 `-exec.jar`。

### 2. 真实 MySQL + RabbitMQ + Redis 集成测试

```powershell
# 自动拉起一次性容器、执行 Flyway 迁移、跑完 12 类 IT（47/47）并清理容器与卷
python scripts/verify_rabbit_mysql_docker.py
```

### 3. 本地 14 容器 Compose + HMAC 回调 + 无头 Chrome E2E

```powershell
# 启动 14 容器（含 Payment/Notification/Admin 5173/MiniApp H5 5174）并跑 HTTP + 浏览器 E2E
python scripts/start_local_stack.py --browser-e2e

# 若已完成 Maven / 前端构建，可跳过构建
python scripts/start_local_stack.py --skip-build --browser-e2e

# 清理容器与数据卷
python scripts/start_local_stack.py --down
```

默认情况下，`docker-compose.local.yml` 中的 `ALOP_LOCAL_PAYMENT_CALLBACK_SECRET` 与 `ALOP_LOCAL_NOTIFICATION_CALLBACK_SECRET` 为空（fail-closed 返回 `503 CALLBACK_VERIFIER_NOT_CONFIGURED`）。通过 `start_local_stack.py` 启动时，脚本会使用 `secrets.token_hex(16)` 为当次运行注入随机临时秘钥并验证 HMAC 回调。

### 4. 全量 27 容器启动与 20 库初始化脚本

```powershell
# 生成包含 16 个 Flyway 域库 + 4 个辅助服务库（infra/workflow/operations/file）的 init-full.sql
python scripts/generate_full_init_sql.py

# 生成本地自签 mTLS PKCS12 证书（仅限本地联调）
python scripts/start_local_stack.py --prepare-only
```

全量编排文件：`deployment/docker-compose/docker-compose.full.yml`（22 个 Java 服务 + MySQL/Redis/RabbitMQ + 2 前端，共 27 个服务）。本地构建镜像 Dockerfile 见 `deployment/Dockerfile.service`。

### 5. 前端构建

```powershell
# 管理端（React + Vite，统一 @/ 别名）
npm --prefix alop-admin-web run build

# 用户端（UniApp Vue3 + Vite，统一 @/ 别名）
npm --prefix alop-miniapp run build:h5
npm --prefix alop-miniapp run build:mp-weixin
```

### 6. Kubernetes 清单与秘钥管理

清单位于 `deployment/k8s/`（Namespace / ConfigMap / Gateway / 21 服务 Deployment & Service / Frontends / Ingress / PrometheusRule 告警规则）。

- **秘钥模板**：`deployment/k8s/secrets.example.yaml`（全部为 `CHANGE_ME` 占位，严禁提交真实秘钥）。
- **最小权限挂载**：`deployment/k8s/services.yaml` 为全部 21 个服务通过 `secretKeyRef` 挂载 `SPRING_DATASOURCE_USERNAME` 与 `SPRING_DATASOURCE_PASSWORD`；仅 `alop-iam` 额外挂载 `ALOP_IAM_KEY_ENCRYPTION_KEY`，仅 `alop-payment` 额外挂载 `ALOP_PAYMENT_CALLBACK_SECRET`，仅 `alop-notification` 额外挂载 `ALOP_NOTIFICATION_CALLBACK_SECRET`。

### 7. 生产上线前外部必做门禁

1. 通过 SealedSecrets / External Secrets Operator 替换 `alop-runtime-secrets` 全部占位值，并接入真实 OAuth 小程序登录交换实现。
2. 使用微信开发者工具对 `alop-miniapp/dist/build/mp-weixin` 完成真机联调。
3. 在目标 K8s 集群执行真实部署、mTLS 证书轮换、全链路压测与告警联动演练。

## 关键文档入口

- [docs/README.md](docs/README.md) — 文档总导航
- [docs/architecture/README.md](docs/architecture/README.md) — 统一架构总览（22 服务矩阵、安全/一致性、ADR-002）
- [docs/development/implementation/README.md](docs/development/implementation/README.md) — OpenAPI 156/156 覆盖审计与各阶段实现报告
- [docs/project-management/PROGRESS.md](docs/project-management/PROGRESS.md) — 当前真实进度唯一台账
