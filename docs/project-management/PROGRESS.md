# Current Progress

> 这里只记录真实已验证的完成项，禁止把 Skeleton 当业务实现；在外部生产门禁完成前，不声明整体生产就绪。文档总导航见 [docs/README.md](../README.md)。

## Current Truth

```text
SPEC                     READY (spec/alop-v7.0/ frozen & byte-for-byte unchanged)
ARCHITECTURE             READY (22/22 Java services: alop-gateway + 21 *-server, 0 placeholders)
OPENAPI COVERAGE         156 / 156 exact path parity (21 / 21 specs at 100%, +50 extended/infra endpoints)
UNIT TESTS               435 / 435 PASS (85 Maven modules, 28 modules with tests)
DOCKER IT SUITE          47 / 47 PASS (12 IT classes on real MySQL 8.4 + RabbitMQ 3.13 + Redis 7)
PACKAGING                22 / 22 executable Fat JARs (6 with exec classifier; 0 missing mysql-connector-j)
DOCKER & FRONTEND E2E    14-container Compose + HMAC webhooks + Chrome CDP E2E PASS; 27/27 full Compose startup smoke PASS
FRONTEND IMPLEMENTATION  alop-admin-web (11 consoles) & alop-miniapp (25 pages, H5 + mp-weixin built; @/ aliases)
PRODUCTION               NOT READY (awaiting real-device WeChat test, K8s cluster deploy/load test, real secrets)
```

## Remaining External / Pre-Production Items

- [ ] 微信小程序开发者工具真机联调（`alop-miniapp/dist/build/mp-weixin`）。
- [ ] 接入真实外部 OAuth 小程序 `code` 交换实现（当前对未校验 `code` 登录 fail-closed 返回 `501 OAUTH_PROVIDER_NOT_CONFIGURED`）。
- [ ] 通过 SealedSecrets / External Secrets Operator 注入真实数据库与 HMAC/KEK 秘钥（替换 `deployment/k8s/secrets.example.yaml` 全部 `CHANGE_ME` 占位符）。
- [ ] 目标 K8s 集群实部署、mTLS 证书轮换、生产级压测与告警联动验证。

## Completed Milestones by Workstream

### TASK-004: Tenant v2 Provisioning Saga (2026-12-17)

详细证据：[implementation/README.md §2](../development/implementation/README.md#2-task-004tenant-v2-provisioning-saga)。

- [x] 可信内部事件执行上下文（`InternalEventContext` + Outbox/Inbox/RabbitMQ 消费链路）。
- [x] V7.0 租户创建与初始化事件契约与 JSON Schema（`tenant.provisioning.requested.v1`、`iam.tenant.provisioning.completed.v1`、`iam.tenant.provisioning.failed.v1`、`tenant.tenant.created.v1`）。
- [x] Tenant v2 本地事务创建（幂等 + `CREATING` + Outbox）、IAM 租户管理员幂等初始化、基础配额/路由策略与 `CREATING -> ACTIVE` Saga 完成。
- [x] `POST /api/platform/v2/tenants` 202 REST 边界与真实 MySQL 8.4 + RabbitMQ 3.13 跨服务 Docker IT（27/27 PASS，容器零残留）。

### TASK-003: IAM Platform Authorization (2026-12-18)

详细证据：[implementation/README.md §3](../development/implementation/README.md#3-task-003iam-平台级授权platform-authorization)。

- [x] IAM V2 独立平台授权表迁移（无 `tenant_id`，无默认绑定）与 `iam-internal.yaml` `POST /internal/iam/v1/platform/authorize` 内部 mTLS 合约。
- [x] RS256 无租户 claim 平台 JWT 校验器与 5 表实时 `ACTIVE` RBAC 鉴权，`server.ssl.client-auth: need` 启动强校验。
- [x] 真实 MySQL 8.4 + RS256 JWT + Tenant v2 实时 HTTP 联调（32/32 PASS，冻结 V1 零变更）。

### TASK-001: JWT / IAM / Gateway Membership Bridge (2026-12-18)

详细证据：[implementation/README.md §4](../development/implementation/README.md#4-task-001jwt--iam--gateway-实时-membership-核验桥接)。

- [x] 接受 ADR-002 内部核验契约（`POST /internal/iam/v1/membership/verify`），`alop-iam-server` 实时核验 `platform_user` + `tenant_user_membership`。
- [x] `alop-gateway` 失败闭环过滤器、防伪头清洗、500ms 超时与 128 有界并发（零重试、零正向缓存）。
- [x] 临时 `keytool` mTLS 握手验证与真实 MySQL 8.4 IT（36/36 PASS）。

### TASK-002: Tenant Lifecycle (Optimistic CAS) & Gateway Admission (2026-12-18)

详细证据：[implementation/README.md §5](../development/implementation/README.md#5-task-002租户生命周期乐观-cas与网关实时准入)。

- [x] 零 `SELECT ... FOR UPDATE` 两阶段乐观 CAS 生命周期编排（`/api/platform/v1/tenants/{tenantId}/{suspend,resume,terminate}`）与 `FailClosedTenantTerminationReadinessChecker`。
- [x] `alop-tenant-server` 内部 mTLS 准入端点（`POST /internal/tenant/v1/admission/verify`）与 `alop-gateway` 并行 `Mono.zip` 实时准入（IAM 优先、精确 `bypass-paths`）。
- [x] 真实 `keytool` mTLS 握手与 MySQL 8.4 `CyclicBarrier(2)` 并发竞态 IT（41/41 PASS）。

### Workstream B: IAM Login, Encrypted RS256 Keys, JWKS & Redis Sessions (2026-12-18)

详细证据：[implementation/README.md §6](../development/implementation/README.md#6-workstream-biam-登录加密-rs256-密钥jwks-与-redis-会话)。

- [x] `iam/V4__iam_signing_key.sql` DB AES-256-GCM 加密 RSA 密钥对乐观锁轮换与只读 `GET /.well-known/jwks.json`。
- [x] `POST /internal/tenant/v1/directory/batch-query` 无锁批量目录查询（零跨库读）。
- [x] Redis 实时会话与登出撤销（fail-closed `503`），以及冻结 V1 `login`/`logout`/`me` 与 MySQL + RabbitMQ + Redis 7 IT（42/42 PASS）。

### Workstream C: Tenant RBAC & Organization / DataScope / ResourceACL (2026-12-18)

详细证据：[implementation/README.md §7](../development/implementation/README.md#7-workstream-c租户内-rbac-与-organization--datascope--resourceacl)。

- [x] `alop-iam-server` 租户内 RBAC（用户/角色/权限树/成员管理与乐观锁禁用）。
- [x] `alop-organization-server` 组织树（物化路径）、管理团队、`resource_acl`、`ownership_history` 与 5 模行级 DataScope 评估引擎。

### Workstream D & Core Business Domains (21/21 Servers)

资产域报告见 [implementation/README.md §8](../development/implementation/README.md#8-workstream-dp1-资产与资源层级alop-asset-server)。

- [x] `alop-asset-server`：资产 → 空间 → 资源层级、冲突组与装修改造拦截。
- [x] `alop-reservation-server`：规范排序乐观 CAS + `resource_occupancy` 重叠防重（含千并发 IT）。
- [x] `alop-crm-server`：线索/客户/商机/报价、归属转移审计与 C 端看房。
- [x] `alop-agreement-server`：合同生命周期、幂等签署、交接与房源转移。
- [x] `alop-billing-server`：可追溯 `calculation_trace` 账单出账与水电/物业/停车计费。
- [x] `alop-payment-server`：幂等支付单/退款单、交易日志与回调验签。
- [x] `alop-finance-server`：应收/收款双乐观锁核销与借贷平衡总账（含 `BusinessClosureSagaIT`）。
- [x] 其余 11 个服务全部完成核心逻辑、`@Configuration` 装配与 REST 控制器闭环（Invoice、AP、OwnerSettlement、Tax、Notification、Operations、Search、File、Workflow、Integration、Infra）。

### OpenAPI Parity & Frontends

详细审计见 [implementation/README.md §1](../development/implementation/README.md#1-openapi-端点覆盖审计156156)。

- [x] 全仓 **21/21** 份 OpenAPI 契约共 **156/156（100%）** 端点精确对齐，另含 50 个扩展/基础设施端点。
- [x] `alop-admin-web`（React + Vite）：统一 `@/` 别名，集成 11 个业务控制台与 `PermissionGuard` 按钮级权限联动。
- [x] `alop-miniapp`（UniApp Vue3 + Vite）：统一 `@/` 别名、`Idempotency-Key`、12 个 `@/api/*` 模块、25/25 交互页面，H5 同源代理与 `build:mp-weixin` 均构建通过。

### Security & Concurrency Hardening

- [x] 全仓 100% 零 `SELECT ... FOR UPDATE` 悲观锁改造（含 `JdbcOutboxStore` Claim Token 乐观租约抢占）。
- [x] 下游统一鉴权/权限闭环：`alop-spring-boot-starter-security` + `alop-spring-boot-starter-datascope`；将 `DownstreamJwtSecurityProperties.protectedPathPrefix` 默认值从 `/api/admin/` 收紧至 `/api/`，修复 10 个 `/api/app/v1/**` 控制器依赖 `alop.tenantContext` 的运行时覆盖缺陷。
- [x] 移除 9 个 `/api/app/v1/**` 控制器不可信 `X-Tenant-Id` 回退，修复 8 个 C 端控制器同租户跨客户/跨收件人 IDOR（强制按 `actor.userId()` 隔离）。
- [x] 移除 `AppAuthV1Controller` 未校验 `code` 免密登录绕过（fail-closed `501 OAUTH_PROVIDER_NOT_CONFIGURED`）；修复 `PaymentLifecycleService`、`InvoiceService` 及内部控制器中 `tenantId <= 0` / 默认 `0` 漏加租户条件问题（`CONDITIONAL_TENANT_SQL=0`）。
- [x] 支付与通知回调统一采用原始报文 HMAC-SHA256 `X-Callback-Signature` fail-closed 校验（未配秘钥返 `503`、缺签/伪签返 `403`），不再信任请求体 `signatureValid`。
- [x] 对齐 `alop-gateway`、`alop-payment`、`alop-notification`、`alop-iam` 精确 `public-paths` 并补齐 4 份 `*ApplicationYamlPolicyTest` 防通配符回归。

### Packaging, Deployment & End-to-End Verification

- [x] 全仓 **22/22** 个 Java 服务启用 Spring Boot `repackage` 可执行 JAR；为被测试编译引用的 6 个模块（`tenant`/`iam`/`reservation`/`agreement`/`billing`/`payment`）补齐 `<classifier>exec</classifier>`。
- [x] 修复 `alop-notification-server` 与 `alop-operations-server` 缺失 `com.mysql:mysql-connector-j` 运行时依赖导致的容器启动崩溃，校验全仓 20 个 JDBC 服务均已打包驱动。
- [x] 交付 `deployment/Dockerfile.service`、27 容器 `docker-compose.full.yml`、20 库 `scripts/generate_full_init_sql.py`（16 Flyway + 4 辅助库）、K8s 清单（含 `frontends.yaml`、`prometheus-alerts.yaml`、`secrets.example.yaml` 与 21 服务最小权限 `secretKeyRef`）。
- [x] 全仓 85 模块 `mvn test -B` **435/435 PASS**；`scripts/verify_rabbit_mysql_docker.py` 12 类真实 MySQL 8.4 + RabbitMQ 3.13 + Redis 7 IT **47/47 PASS**。
- [x] 14 容器 `docker-compose.local.yml`（含 Payment/Notification HMAC 临时秘钥实测与 `/api/app/v1/**` 负向安全断言）+ 无头 Chrome CDP E2E（`5173` Admin + `5174` MiniApp H5）PASS。
- [x] `docker-compose.full.yml` 其余 13 个微服务分批实机启动冒烟 `13/13` 达 `running/healthy` 并返回 fail-closed `401`（全仓 **27/27** 服务完成真实容器启动验证），容器与卷零残留。
