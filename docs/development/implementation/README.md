# ALOP Cloud 实现与审计报告汇总

> 本文件汇总 `docs/development/implementation/` 下的 OpenAPI 覆盖审计与各阶段任务（`TASK-001`–`TASK-004`、`Workstream B/C/D`）实现验收记录；当前整体进度请以 [PROGRESS.md](../../project-management/PROGRESS.md) 为准。

## 目录

- [1. OpenAPI 端点覆盖审计（156/156）](#1-openapi-端点覆盖审计156156)
- [2. TASK-004：Tenant v2 Provisioning Saga](#2-task-004tenant-v2-provisioning-saga)
- [3. TASK-003：IAM 平台级授权（Platform Authorization）](#3-task-003iam-平台级授权platform-authorization)
- [4. TASK-001：JWT / IAM / Gateway 实时 Membership 核验桥接](#4-task-001jwt--iam--gateway-实时-membership-核验桥接)
- [5. TASK-002：租户生命周期（乐观 CAS）与网关实时准入](#5-task-002租户生命周期乐观-cas与网关实时准入)
- [6. Workstream B：IAM 登录、加密 RS256 密钥、JWKS 与 Redis 会话](#6-workstream-biam-登录加密-rs256-密钥jwks-与-redis-会话)
- [7. Workstream C：租户内 RBAC 与 Organization / DataScope / ResourceACL](#7-workstream-c租户内-rbac-与-organization--datascope--resourceacl)
- [8. Workstream D：P1 资产与资源层级（alop-asset-server）](#8-workstream-dp1-资产与资源层级alop-asset-server)

> 各分阶段报告中的单测/IT 计数与“剩余范围”均记录该切片完成当时的事实；全仓最新综合结果见 [PROGRESS.md](../../project-management/PROGRESS.md)（当前 `435/435` 单测、`47/47` Docker IT、14 容器 HMAC + Chrome CDP E2E、27/27 容器启动冒烟）。

---

## 1. OpenAPI 端点覆盖审计（156/156）

> 对照 `spec/alop-v7.0/04-openapi/*.yaml` 与 `backend/*-server/src/main/java/**/interfaces/**/*Controller.java` 自动扫描核查。

- **OpenAPI 契约总文件数**：21 份（**21/21 份全部达 100% 端点对齐**）
- **契约定义总端点数**：156
- **按 METHOD + 规范化路径精确匹配已覆盖数**：156 / 156（**100%**，剩余缺口 `0`）
- **当前控制器总端点数**：206（156 项契约端点 + 50 项扩展/简化路径/基础设施端点）

| OpenAPI 契约 | 已匹配 | 契约总数 | 覆盖率 | 未匹配缺口 |
|---|---:|---:|---:|---:|
| `agreement-extensions.yaml` | 7 | 7 | 100% | 0 |
| `agreement.yaml` | 5 | 5 | 100% | 0 |
| `ap.yaml` | 5 | 5 | 100% | 0 |
| `app-portal.yaml` | 24 | 24 | 100% | 0 |
| `asset.yaml` | 5 | 5 | 100% | 0 |
| `billing.yaml` | 4 | 4 | 100% | 0 |
| `crm.yaml` | 6 | 6 | 100% | 0 |
| `finance-extensions.yaml` | 8 | 8 | 100% | 0 |
| `finance.yaml` | 10 | 10 | 100% | 0 |
| `iam-internal.yaml` | 2 | 2 | 100% | 0 |
| `iam.yaml` | 16 | 16 | 100% | 0 |
| `invoice.yaml` | 6 | 6 | 100% | 0 |
| `notification.yaml` | 13 | 13 | 100% | 0 |
| `owner-settlement.yaml` | 5 | 5 | 100% | 0 |
| `payment.yaml` | 13 | 13 | 100% | 0 |
| `reservation.yaml` | 8 | 8 | 100% | 0 |
| `tax.yaml` | 4 | 4 | 100% | 0 |
| `tenant-internal.yaml` | 2 | 2 | 100% | 0 |
| `tenant-v2.yaml` | 1 | 1 | 100% | 0 |
| `tenant.yaml` | 4 | 4 | 100% | 0 |
| `utility-parking.yaml` | 8 | 8 | 100% | 0 |

### 扩展 / 简化路径 / 基础设施端点清单（50 项）

- `GET /.well-known/jwks.json` (`JwksController.java`)
- `GET /api/admin/v1/customers/{customerId}` (`CrmV1Controller.java`)
- `GET /api/admin/v1/files/bindings` (`FileV1Controller.java`)
- `GET /api/admin/v1/infra/configs` (`InfraV1Controller.java`)
- `GET /api/admin/v1/infra/dicts/{dictType}` (`InfraV1Controller.java`)
- `GET /api/admin/v1/infra/health` (`InfraV1Controller.java`)
- `GET /api/admin/v1/infra/metadata` (`InfraV1Controller.java`)
- `GET /api/admin/v1/integration/audits` (`IntegrationV1Controller.java`)
- `GET /api/admin/v1/integration/tasks` (`IntegrationV1Controller.java`)
- `GET /api/admin/v1/organizations` (`OrganizationV1Controller.java`)
- `GET /api/admin/v1/payments/{paymentNo}` (`PaymentV1Controller.java`)
- `GET /api/admin/v1/search` (`SearchV1Controller.java`)
- `GET /api/admin/v1/tax/rules/effective-rate` (`TaxV1Controller.java`)
- `GET /api/admin/v1/workflow/instances` (`WorkflowV1Controller.java`)
- `GET /api/admin/v1/workflow/tasks/pending` (`WorkflowV1Controller.java`)
- `POST /api/admin/v1/ap/payables/{payableId}/payout` (`ApV1Controller.java`)
- `POST /api/admin/v1/assets/{assetId}/spaces` (`AssetV1Controller.java`)
- `POST /api/admin/v1/auth/switch-tenant` (`AuthV1Controller.java`)
- `POST /api/admin/v1/bills/{billId}/issue` (`BillingV1Controller.java`)
- `POST /api/admin/v1/bills` (`BillingV1Controller.java`)
- `POST /api/admin/v1/conflict-groups` (`AssetV1Controller.java`)
- `POST /api/admin/v1/customers/{customerId}/transfer-owner` (`CrmV1Controller.java`)
- `POST /api/admin/v1/customers` (`CrmV1Controller.java`)
- `POST /api/admin/v1/data-scope/evaluate` (`OrganizationV1Controller.java`)
- `POST /api/admin/v1/files/initiate` (`FileV1Controller.java`)
- `POST /api/admin/v1/files/{fileId}/bind` (`FileV1Controller.java`)
- `POST /api/admin/v1/files/{fileId}/complete` (`FileV1Controller.java`)
- `POST /api/admin/v1/finance/allocations` (`FinanceV1Controller.java`)
- `POST /api/admin/v1/infra/dicts` (`InfraV1Controller.java`)
- `POST /api/admin/v1/infra/secrets/{secretKey}/rotate` (`InfraV1Controller.java`)
- `POST /api/admin/v1/infra/secrets` (`InfraV1Controller.java`)
- `POST /api/admin/v1/integration/exports` (`IntegrationV1Controller.java`)
- `POST /api/admin/v1/integration/imports` (`IntegrationV1Controller.java`)
- `POST /api/admin/v1/integration/tasks/{taskId}/cancel` (`IntegrationV1Controller.java`)
- `POST /api/admin/v1/integration/tasks/{taskId}/manual-required` (`IntegrationV1Controller.java`)
- `POST /api/admin/v1/integration/tasks/{taskId}/resolve` (`IntegrationV1Controller.java`)
- `POST /api/admin/v1/integration/tasks/{taskId}/retry` (`IntegrationV1Controller.java`)
- `POST /api/admin/v1/invoices/applications` (`InvoiceV1Controller.java`)
- `POST /api/admin/v1/management-teams` (`OrganizationV1Controller.java`)
- `POST /api/admin/v1/notifications/enqueue` (`NotificationV1Controller.java`)
- `POST /api/admin/v1/organizations` (`OrganizationV1Controller.java`)
- `POST /api/admin/v1/payments/callback` (`PaymentV1Controller.java`)
- `POST /api/admin/v1/payments` (`PaymentV1Controller.java`)
- `POST /api/admin/v1/renovations` (`AssetV1Controller.java`)
- `POST /api/admin/v1/resource-acls` (`OrganizationV1Controller.java`)
- `POST /api/admin/v1/work-orders/{workOrderId}/complete` (`OperationsV1Controller.java`)
- `POST /api/admin/v1/work-orders` (`OperationsV1Controller.java`)
- `POST /api/admin/v1/workflow/instances` (`WorkflowV1Controller.java`)
- `POST /api/admin/v1/workflow/tasks/{taskId}/complete` (`WorkflowV1Controller.java`)
- `PUT /api/admin/v1/infra/configs/{configKey}` (`InfraV1Controller.java`)

---

## 2. TASK-004：Tenant v2 Provisioning Saga

按 `docs/superpowers/specs/2026-10-27-tenant-provisioning-design.md` 与 `docs/superpowers/plans/2026-10-27-tenant-provisioning.md` 实施：

- **可信内部事件执行（`48b5f7b`..`7d828d5`）**：新增 `InternalEventContext` 与受控 Outbox/Inbox/Rabbit 消费链路，不伪造租户 Membership。
- **事件合约（`b476d12`..`cf96f0c`）**：注册 `tenant.provisioning.requested.v1`、`iam.tenant.provisioning.completed.v1`、`iam.tenant.provisioning.failed.v1`、`tenant.tenant.created.v1` 至 `event-registry.yaml`、`registry.md`、`EVENT-PRODUCER-CONSUMER-MATRIX.yaml`。
- **Tenant 创建事务与 Outbox（`3ad721c`..`375213e`）**：单本地事务提交幂等记录、`CREATING` 租户、`tenant.provisioning.requested.v1` Outbox 与 `TENANT_CREATE_ACCEPTED` 重放载荷（`adminUserId`/`timezone`/`currency` 纳入请求哈希）。
- **IAM 管理员初始化（`bd6af7a`..`a9cbccd`）**：校验既有 `ACTIVE` `platform_user`，幂等绑定 `tenant_user_membership`、`TENANT_ADMIN`（仅限 `tenant:user:manage`、`tenant:role:manage`、`organization:team:manage` 三项权限）与 `user_role`；确定性拒绝写入 `integration_task`。
- **Tenant 完成与基础初始化（`b978e17`）**：实现 `TenantProvisioningPolicy`、`TenantProvisioningCompletionService`、`TenantProvisioningConsumer` 等，校验 `tenantCreateRequestId`、初始化 `tenant_quota`/`tenant_feature`/`tenant_route`，同事务推进 `CREATING -> ACTIVE`（`version` 0→1）并发出 `tenant.tenant.created.v1`。
- **REST 202 边界（`f283dc0`）**：`POST /api/platform/v2/tenants`（`tenant/V2__tenant_create_request_id.sql`、`04-openapi/tenant-v2.yaml`）先校验后鉴权，失败闭环调用 HTTPS/mTLS `IamPlatformAuthorizationClient`。
  - `202`：`{ tenantId, tenantCreateRequestId, status: "CREATING", version: 0 }`（同 `Idempotency-Key` 幂等重放）
  - 错误映射：`400 TENANT_INVALID_REQUEST`、`403 TENANT_ACCESS_DENIED`、`404 TENANT_PACKAGE_NOT_FOUND`、`409 IDEMPOTENCY_KEY_CONFLICT` / `TENANT_CREATE_REQUEST_CONFLICT`、`503 TENANT_CREATE_NOT_READY`
- **真实 Docker IT 与审查加固（`c328770`、`7e5a6d9`）**：新增 `IntegrationTenantProvisioningIT` 与 `scripts/verify_rabbit_mysql_docker.py`，覆盖正常闭环、重复投递、禁用管理员、缺失路由政策、瞬态 Outbox 失败回滚与 RabbitMQ 重投恢复、Outbox 重试与死信任务、毒消息隔离（Quarantine）；提取 `TenantCreateErrors`、收紧 Bearer ASCII/长度校验、Savepoint 冲突回滚。
- **当时验证快照（`7e5a6d9`）**：Framework `65/65`、IAM `61/61`、Tenant `105/105`、Docker IT **`27/27 PASS`**、`test_tenant_provisioning_events.py` `8/8`、冻结 V1 文件（`iam/V1`、`tenant/V1`、`integration/V1`、`tenant.yaml`）零变更。

---

## 3. TASK-003：IAM 平台级授权（Platform Authorization）

按 `docs/superpowers/specs/2026-10-26-task-003-iam-platform-authorization-design.md` 与 `docs/superpowers/plans/2026-10-26-task-003-iam-platform-authorization.md` 实施：

- **V2 迁移与内部合约（`abc4ff5`）**：新增 `iam/V2__platform_authorization.sql`（`platform_role`、`platform_permission`、`platform_role_permission`、`platform_user_role`，无 `tenant_id`、无默认用户绑定，目录种子 `PLATFORM_TENANT_OPERATOR` -> `platform:tenant:create`）；新增 `04-openapi/iam-internal.yaml`（`POST /internal/iam/v1/platform/authorize`）并登记 `IAM-PLATFORM-AUTH-001`。
- **平台 JWT 与 RBAC 鉴权（`29e56fb`、`bd52f48`）**：实现 `JwtPlatformAuthorizer`（严格 RS256、`iss`/`aud`/`exp`/`nbf`/`iat`、正整数 `sub`、无需租户 claim）与 `JdbcPlatformAuthorizationAuthority`（5 表实时 `ACTIVE` 查询，禁读租户 membership/role 表）；`PlatformAuthorizationController` 强校验 `server.ssl.client-auth: need`。
- **Docker IT 与加固（`a074b62`、`073af71`）**：新增 `IntegrationIamPlatformAuthorizationIT`；强制 JWKS `https://`、有界超时（`100ms..10s`）与自定义 `claimSetConverter()`（支持无 `iat` 的合规 RFC 7519 JWT）。
- **允许/拒绝契约**：五表全 `ACTIVE` + 合法平台 JWT → `200 { userId, permissionCode }`；异常令牌 → `401`；禁用/撤销/仅租户成员 → `403`；非法请求 → `400`；依赖故障 → `503 IAM_UNAVAILABLE`。
- **当时验证快照（`073af71`）**：Framework `65/65`、IAM `112/112`、Tenant `105/105`、Docker IT **`32/32 PASS`**、冻结 V1 文件（`iam/V1`、`tenant/V1`、`integration/V1`、`iam.yaml`、`tenant.yaml`）零变更。

---

## 4. TASK-001：JWT / IAM / Gateway 实时 Membership 核验桥接

> 范围说明：覆盖 `alop-gateway` ↔ `alop-iam-server` 实时 Membership 核验桥接与临时证书 mTLS 握手证据（不代表生产 mTLS 部署完成）。

- **ADR-002 契约（`a8695c5`）**：接受 `POST /internal/iam/v1/membership/verify`（见 [architecture/README.md §7](../../architecture/README.md#7-adr-002内部-jwt--iam--gateway-实时-membership-核验桥接)），登记 `IAM-GATEWAY-AUTH-001`。
- **IAM 内部端点（`c23e3f8`）**：新增 `JdbcMembershipAuthority`（实时 `ACTIVE` 查询 `platform_user` + `tenant_user_membership`，零正向缓存）、`JwtMembershipAuthenticator`、`MembershipVerificationController` 与共享 `IamJwtConfiguration`。
- **Gateway 失败闭环过滤器与 mTLS 握手（`c4de733`）**：实现 `GatewayJwtTenantFilter`、`GatewayAuthRoutePolicy`、`IamMembershipAuthorityClient`（`500ms` 超时、`128` 并发上限、零重试、零正向缓存）、`GatewayTenantSecurityConfiguration`；`GatewayIamMtlsHandshakeTest` 使用 `@TempDir` 临时 `keytool` 证书对 `setNeedClientAuth(true)` 完成正/反双向 TLS 验证（仓库零证书残留）。
- **Docker IT 与审查加固（`35b79de`、`38f7e73`）**：新增 `IntegrationIamMembershipIT`；增加 `@Qualifier("iamMembershipWebClient")`、JWKS `256KB` 上限与禁重定向、`iam-internal.yaml` 错误 Schema。
- **当时验证快照**：Framework `65/65`、Gateway `21/21`、IAM `140/140`、Tenant `105/105`、Docker IT **`36/36 PASS`**、冻结 V1 文件零变更。
- **记录的待办**：`SPEC-GAP-TASK-001-002`（完整 TTL/时钟偏移/轮换/公开路径策略）与单端口 `:48101` 按路径 X.509 客户端身份隔离（SPIFFE/Spring Security X.509）。

---

## 5. TASK-002：租户生命周期（乐观 CAS）与网关实时准入

按 `docs/superpowers/specs/2026-12-18-task-002-tenant-lifecycle-admission-design.md` 与 `docs/superpowers/plans/2026-12-18-task-002-tenant-lifecycle-admission.md` 实施：

- **设计、权限与内部准入契约（`98c4c47`、`b60c4eb`）**：`DOMAIN-SPEC.md` §9 对齐两阶段乐观 CAS（零 `SELECT FOR UPDATE`）；新增 `iam/V3__platform_tenant_lifecycle_permissions.sql`（`platform:tenant:suspend`）；新增 `04-openapi/tenant-internal.yaml`（`POST /internal/tenant/v1/admission/verify`、`TENANT-LIFECYCLE-ADMISSION-001`）及 4 份生命周期 Outbox JSON Schema（`suspended`/`resumed`/`terminating`/`terminated`）。
- **乐观 CAS 生命周期与冻结 V1 REST（`7aeae49`）**：实现 `JdbcTenantLifecycleRepository`（`WHERE id = ? AND status = ? AND version = ?`）、`FailClosedTenantTerminationReadinessChecker`、`JdbcTenantLifecycleEventPublisher`、`TenantLifecycleService` 与 `TenantLifecycleV1Controller`（`/api/platform/v1/tenants/{tenantId}/{suspend,resume,terminate}`）。
- **Tenant 内部 mTLS 准入与 Gateway 并行核验（`91f11d7`、`0cdd817`）**：实现 `TenantAdmissionController` 与 `TenantAdmissionClient`（零 `Authorization` 透传、`16KB` 上限、`500ms` 超时、`128` 并发、零重试、零正向缓存）；`GatewayJwtTenantFilter` 通过 `Mono.zip` 并行核验 IAM 与 Tenant（IAM 优先防探测、精确 `bypass-paths`）；`GatewayTenantMtlsHandshakeTest` 完成临时 `keytool` 正/反双向 TLS 验证。
- **Docker IT 与对抗审查修复（`ce7c2e5`、`b34ee06`）**：新增 `IntegrationTenantLifecycleAndAdmissionIT`（`CyclicBarrier(2)` 验证 `409 OPTIMISTIC_LOCK_CONFLICT` + Outbox 失败真实 MySQL 回滚）；修复控制字符/Unicode 空白校验、JVM `Error` 安全回滚与 `TenantLifecycleConfigurationTest`。
- **当时验证快照**：Framework `65/65`、IAM `140/140`、Tenant `136/136`、Gateway `28/28`、Docker IT **`41/41 PASS`**、冻结 V1 文件与 `permissions.yaml` 零变更。
- **记录的待办**：单端口 `:48100` 按路径 X.509 主体隔离、套餐/配额/特性/品牌/支持会话 CRUD、到期自动过期调度与跨服务注销就绪适配器。

---

## 6. Workstream B：IAM 登录、加密 RS256 密钥、JWKS 与 Redis 会话

- **设计与契约（`c41ac6a`、`69463ff`）**：新增 `iam/V4__iam_signing_key.sql`；扩展 `tenant-internal.yaml` 增加 `POST /internal/tenant/v1/directory/batch-query`（`IAM-AUTH-JWKS-001`）。
- **Tenant 批量目录查询（`63fc420`）**：无锁 `JdbcTenantDirectoryRepository` + `TenantDirectoryInternalController`（零跨库读，Tenant `138/138 PASS`）。
- **加密 RS256 密钥与 JWKS（`c8f5f82`）**：`AesGcmPrivateKeyCipher`（256-bit 外部主密钥、12B 随机 IV、`kid:alg` AAD）、乐观 CAS `JdbcIamSigningKeyRepository`、`IamSigningKeyService`（`ACTIVE -> VERIFY_ONLY -> RETIRED`）与只读 `JwksController`（`GET /.well-known/jwks.json`）。
- **Redis 会话与 V1 Auth（`22d0017`）**：`RedisAuthSessionStore`（fail-closed `503`）、`HttpTenantDirectoryClient`、`JwtTokenIssuer`、`AuthService`（BCrypt 常量时间校验与防枚举）、`AuthV1Controller`（`/login`、`/logout`、`/me`）及 `JwtMembershipAuthenticator` 会话联动（IAM `143/143 PASS`）。
- **Docker IT**：`scripts/verify_rabbit_mysql_docker.py` 集成 `redis:7-alpine` 与 `iam/V4`，`IntegrationIamAuthAndJwksIT` 通过（**`42/42 PASS`**，容器零残留），冻结 V1 文件与 `permissions.yaml` 零变更。

---

## 7. Workstream C：租户内 RBAC 与 Organization / DataScope / ResourceACL

- **C1 — IAM 租户内 RBAC（`8299899`）**：实现无锁、租户隔离的 `TenantRbacRepository` / `JdbcTenantRbacRepository` / `TenantRbacService`，覆盖用户 CRUD/乐观 CAS 禁用、角色 CRUD、权限树分组、租户成员增删与实时权限校验（IAM **`144/144 PASS`**）。
- **C2 — Organization 与 DataScope 引擎**：基于冻结 `organization/V1__init.sql` 实现 `JdbcOrganizationRepository` 与 `OrganizationDataScopeService`（物化 `path`/`level_no` 组织树、`management_team`、`team_resource_relation`、`resource_acl`、`ownership_history`），支持 `ALL`、`ORG_AND_SUB`、`ORG_ONLY`、`TEAM`、`SELF` 与 `ResourceACL` 行级评估。

---

## 8. Workstream D：P1 资产与资源层级（`alop-asset-server`）

- **`JdbcAssetRepository`**：基于冻结 `asset/V1__init.sql` 实现无锁、租户隔离的 `asset`、`asset_space`、`resource_unit`、`resource_conflict_group`、`resource_conflict_group_member`、`renovation_order` 持久化，资产提交使用乐观 CAS（`WHERE tenant_id = ? AND id = ? AND status = 'DRAFT' AND version = ? AND deleted = 0`），零 `SELECT ... FOR UPDATE`。
- **`AssetHierarchyService` & `AssetHierarchyServiceTest`**：覆盖层级创建、乐观 CAS 提交、`WHOLE_VS_ROOM` 冲突组扩展、装修改造时间重叠跨冲突组拦截及跨租户拒绝。
