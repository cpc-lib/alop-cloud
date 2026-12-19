# Current Progress

> 这里只记录真实完成项，禁止把 Skeleton 当业务实现。

## Repository Baseline

- Repository: `alop-cloud-v1.1-spec-integrated`
- SPEC: `ALOP-SaaS V7.0 Frozen Codegen Baseline`
- Development mode: `1 developer + AI`

## Completed

- [x] 完整 V7.0 SPEC 集成
- [x] SPEC 原始结构校验 PASS
- [x] 21 个业务/平台服务 `api + server` 工程骨架
- [x] 18 个 framework module 骨架
- [x] Gateway skeleton
- [x] React admin skeleton
- [x] UniApp 用户端完整开发目录（页面/API/Store/Request/Types）
- [x] yudao-cloud adaptation architecture
- [x] 80 周 / 40 Sprint 项目计划
- [x] Milestones / Release Plan
- [x] Docker base skeleton

## Not Yet Implemented (Remaining Spec Gaps)

- [x] `spec/alop-v7.0/04-openapi/*.yaml` 全量 156 契约端点 100% 对齐（详见 [OPENAPI-COVERAGE-AUDIT.md](../development/implementation/OPENAPI-COVERAGE-AUDIT.md)：精确匹配 **156/156**、**21/21** 份契约达 100% 对齐，另有 50 个扩展/基础设施扩展端点）
- [x] UniApp (`alop-miniapp`) 25/25 交互页面全量落盘、`alop-admin-web` 全量 11 个业务控制台补齐、`vue-tsc --noEmit` / `uni build -p h5` / `tsc --noEmit && vite build` 通过，且 12 容器 Docker Compose 联调栈（`5173` Admin + `5174` MiniApp H5 + `IAM/Tenant/Asset/Reservation/CRM/Billing/Gateway` + MySQL/Redis/RabbitMQ）HTTP 与无头 Chrome UI 真实联调通过
- [ ] 微信小程序真机联调、其余后端服务全量容器化与生产级可观测性告警上线发布（未声明整体生产就绪）

## Current Truth

```text
SPEC                     READY
ARCHITECTURE             READY
PROJECT SKELETON         READY (21/21 servers + Gateway implemented; 0 placeholder servers remaining)
BUSINESS IMPLEMENTATION  CORE DOMAINS IMPLEMENTED & TESTED (427 unit tests + 47 Docker IT + 12-container Chrome E2E PASS; 22/22 executable JARs repackaged; 156/156 exact OpenAPI path parity, 21/21 specs at 100%)
FRONTEND IMPLEMENTATION  ADMIN WEB & UNIAPP H5/MP-WEIXIN ALL BUILT & H5 CHROME E2E VERIFIED (all @/ aliases, 11 Admin tabs, 25 MiniApp pages, 12-container Compose + 5173/5174 CDP Chrome E2E PASS)
PRODUCTION               NOT READY
```

## TASK-004: Tenant v2 Provisioning Saga (2026-12-17)

详细实现证据见 [TASK-004-TENANT-PROVISIONING.md](../development/implementation/TASK-004-TENANT-PROVISIONING.md)。

- [x] 可信内部事件执行上下文（`InternalEventContext` + Outbox/Inbox/Rabbit 内部消费链路）
- [x] V7.0 租户创建与初始化事件合约与 JSON Schema 注册（`tenant.provisioning.requested.v1`、`iam.tenant.provisioning.completed.v1`、`iam.tenant.provisioning.failed.v1`、`tenant.tenant.created.v1`）
- [x] Tenant v2 本地事务创建（幂等记录 + `CREATING` 租户 + 请求 Outbox 同事务提交与重放）
- [x] IAM 租户管理员幂等初始化（仅绑定既有 `ACTIVE` `platform_user`，`TENANT_ADMIN` 严格绑定 3 项批准权限，冲突转人工 `integration_task`）
- [x] Tenant 基础初始化策略与完成 Saga（`tenant_quota`、`tenant_feature`、`tenant_route`、`CREATING -> ACTIVE` 与 `tenant.tenant.created.v1` 同事务提交）
- [x] `POST /api/platform/v2/tenants` 202 `CREATING` REST 边界、fail-closed HTTPS/mTLS 平台授权客户端、V2 增量迁移与 OpenAPI/注册表更新
- [x] 真实 MySQL 8.4 + RabbitMQ 3.13 跨服务 Docker 集成验证（27/27 PASS，含重复投递、禁用管理员、路由缺失、瞬态故障重投恢复、Outbox 重试/死信任务与毒消息隔离，容器零残留）
- [ ] 全系统业务域实现、前后端生产页面与整体生产发布就绪（未声明整体生产就绪）

## TASK-003: IAM Platform Authorization (2026-12-18)

详细实现证据见 [TASK-003-IAM-PLATFORM-AUTHORIZATION.md](../development/implementation/TASK-003-IAM-PLATFORM-AUTHORIZATION.md)。

- [x] IAM V2 独立平台授权表迁移（`platform_role`、`platform_permission`、`platform_role_permission`、`platform_user_role`，无 `tenant_id`，无默认用户绑定）
- [x] `iam-internal.yaml` 内部 mTLS 合约（`POST /internal/iam/v1/platform/authorize`）及 `DOMAIN-SPEC.md` / `API-CATALOG.yaml` / `TRACEABILITY-MATRIX.csv` 更新
- [x] RS256 无租户 claim 平台 JWT 校验器与 5 表实时 ACTIVE 平台 RBAC JDBC 鉴权（禁止读取租户 membership/role 表，支持无 `iat` 合法 JWT，严格 HTTPS JWKS 与有界超时）
- [x] `PlatformAuthorizationController` fail-closed 400/401/403/503 映射与 `server.ssl.client-auth: need` 启动强校验
- [x] 真实 MySQL 8.4 + RS256 RSA 签名 JWT + Tenant v2 实时 HTTP 联调集成验证（32/32 PASS，含撤销立即生效、仅租户成员拒绝与冻结 V1 零变更）
- [ ] TASK-003 其余范围（Organization 树、ManagementTeam、DataScope、Resource ACL 与公开角色管理接口）及后续业务域尚未实现


## TASK-001: JWT/IAM/Gateway Membership Verification Bridge + mTLS Evidence (2026-12-18)

详细实现证据见 [TASK-001-IAM-GATEWAY-BRIDGE.md](../development/implementation/TASK-001-IAM-GATEWAY-BRIDGE.md)。

- [x] 接受 ADR-002 内部 Membership 核验契约（`POST /internal/iam/v1/membership/verify`，`iam-internal.yaml` 错误响应 schema、`API-CATALOG.yaml` 与 `TRACEABILITY-MATRIX.csv` `IAM-GATEWAY-AUTH-001`），保持冻结 V1 DDL 与公开 `iam.yaml`/`tenant.yaml` 零变更
- [x] `alop-iam-server` 实时 Membership 核验端点（独立 RS256 验签、实时 `platform_user` + `tenant_user_membership` `ACTIVE` JDBC 查询、零正向缓存、共享 `IamJwtConfiguration` 256KB JWKS 上限与禁重定向、`server.ssl.client-auth: need`）
- [x] `alop-gateway` 失败闭环过滤器与 mTLS 客户端（全路由防伪造身份头与属性清理、精确公开路径白名单、本地 RS256 防线、默认 500ms 超时与 128 有界并发、零重试、`@Qualifier("iamMembershipWebClient")` 隔离、`HTTPS` 主机名校验与禁重定向）
- [x] 可重复真实 mTLS 握手验证（`GatewayIamMtlsHandshakeTest` 使用临时 JDK `keytool` CA/server/`CN=alop-gateway` 客户端证书对抗 `needClientAuth=true`，验证合法客户端成功与无客户端证书 fail-closed 503，仓库无证书残留）
- [x] 真实 MySQL 8.4 + RS256 RSA 签名 JWT 集成验证（`IntegrationIamMembershipIT` 4/4，Docker 集成套件总计 36/36 PASS，容器零残留）
- [ ] TASK-001 其余范围（登录/刷新/JWKS 签发轮换、单端口多内部端点按路径 X.509 主体隔离、可观测性指标追踪、`SPEC-GAP-TASK-001-002` 最终关闭）、`TASK-002` 租户生命周期联动与整体 V7.0 生产就绪尚未完成

## TASK-002: Tenant Lifecycle (Optimistic CAS) & Gateway Live Admission (2026-12-18)

详细实现证据见 [TASK-002-TENANT-LIFECYCLE-ADMISSION.md](../development/implementation/TASK-002-TENANT-LIFECYCLE-ADMISSION.md)。

- [x] 生命周期事件与内部准入合约冻结（`DOMAIN-SPEC.md` §9 对齐无 `SELECT FOR UPDATE` 乐观锁、`iam/V3__platform_tenant_lifecycle_permissions.sql` 新增 `platform:tenant:suspend`、`tenant-internal.yaml` `POST /internal/tenant/v1/admission/verify`、`error-codes.yaml` / `API-CATALOG.yaml` / `TRACEABILITY-MATRIX.csv` `TENANT-LIFECYCLE-ADMISSION-001` 及 4 份生命周期 Outbox JSON Schema 与事件矩阵，保持冻结 V1 DDL、`iam.yaml`、`tenant.yaml`、`permissions.yaml` 零变更）
- [x] `alop-tenant-server` 零 `SELECT ... FOR UPDATE` 两阶段乐观锁生命周期编排与冻结 V1 REST 端点（`/api/platform/v1/tenants/{tenantId}/{suspend,resume,terminate}`、`WHERE id = ? AND status = ? AND version = ?` 原子 CAS + 同事务 Outbox、`FailClosedTenantTerminationReadinessChecker` 默认拒绝、原始输入控制字符/Unicode 空白校验与 `Error` 安全回滚）
- [x] `alop-tenant-server` 内部 mTLS 实时准入端点（`POST /internal/tenant/v1/admission/verify`，无锁点查 `tenant.status`，`ACTIVE` 放行、非 `ACTIVE` 返回 `403 TENANT_DISABLED`、缺失返回 `404 TENANT_NOT_FOUND`、故障 fail-closed `503 TENANT_UNAVAILABLE`，强制 `server.ssl.client-auth: need`）
- [x] `alop-gateway` 并行 mTLS 租户状态准入与真实 mTLS 握手验证（`Mono.zip` 并行核验 IAM Membership 与 Tenant `ACTIVE` 状态、确定性 IAM 优先防探测顺序、精确 `bypass-paths`、零 `Authorization` 透传、500ms 超时与 128 有界并发及 `doOnTerminate`+`doFinally` 原子释放、`GatewayTenantMtlsHandshakeTest` 临时 `keytool` 正/反双向 TLS 验证，仓库零证书残留）
- [x] 真实 MySQL 8.4 + RS256 RSA 签名 JWT 集成验证（`IntegrationTenantLifecycleAndAdmissionIT` 5/5，含 `CyclicBarrier(2)` 确定性 `OPTIMISTIC_LOCK_CONFLICT` 并发竞态、真实 MySQL Outbox 失败原子回滚、租户 A/B 隔离与 `iam/V3` 迁移，Docker 集成套件总计 41/41 PASS，容器零残留）
- [ ] TASK-002 其余范围（套餐/配额/特性/配置/路由/品牌/支持会话管理 API、到期自动过期调度、跨服务注销就绪检查适配器、`finalizeTermination` 触发入口、单端口 `:48100` 按路径 X.509 主体隔离）及后续路线（B: IAM 登录/签发/JWKS、C: 租户 RBAC/组织/数据权限、D: 资产域与整体 V7.0 生产就绪）尚未完成

## Workstream B: IAM Login, DB-Encrypted RS256 Keys, JWKS & Redis Sessions (2026-12-18)

详细实现证据见 [WORKSTREAM-B-IAM-AUTH-JWKS.md](../development/implementation/WORKSTREAM-B-IAM-AUTH-JWKS.md)。

- [x] `iam/V4__iam_signing_key.sql` 增量迁移与 `tenant-internal.yaml` 内部批量目录查询契约（`POST /internal/tenant/v1/directory/batch-query`），保持冻结 V1 DDL、`iam.yaml`、`tenant.yaml`、`permissions.yaml` 零变更
- [x] `alop-tenant-server` 无锁批量目录查询端点 `POST /internal/tenant/v1/directory/batch-query`（严格零跨库读）
- [x] `alop-iam-server` 数据库 AES-256-GCM 加密 RSA 密钥对管理（零 `FOR UPDATE` 乐观锁轮换 `ACTIVE -> VERIFY_ONLY -> RETIRED`）与公开只读 `GET /.well-known/jwks.json`
- [x] `alop-iam-server` Redis 实时会话与撤销（fail-closed `503`）、冻结 V1 `POST /api/admin/v1/auth/login`、`POST /api/admin/v1/auth/logout`、`GET /api/admin/v1/auth/me` 与 `JwtMembershipAuthenticator` 会话联动
- [x] 真实 MySQL 8.4 + RabbitMQ 3.13 + Redis 7 Docker 集成验证（42/42 PASS，含登录、`/auth/me`、`/membership/verify`、登出即时撤销、密钥轮换/退役与 Redis 故障 fail-closed，容器零残留）
- [ ] 后续路线（C: IAM 租户内 RBAC/Organization/ManagementTeam/DataScope/ResourceACL、D: P1 `alop-asset` 资产域、以及整体 V7.0 生产就绪）尚未完成

## Workstream C: IAM Tenant RBAC & Organization / DataScope / ResourceACL (2026-12-18)

详细实现证据见 [WORKSTREAM-C-RBAC-ORG-DATASCOPE.md](../development/implementation/WORKSTREAM-C-RBAC-ORG-DATASCOPE.md)。

- [x] C1 `alop-iam-server` 租户内 RBAC（`JdbcTenantRbacRepository` + `TenantRbacService`：租户隔离用户/角色/权限树/成员管理、实时权限码校验、无 `FOR UPDATE` 乐观锁禁用，144/144 PASS）
- [x] C2 `alop-organization-server` 组织树（`path`/`level_no` 物化路径）、管理团队与资源关联、`resource_acl`、`ownership_history` 及 `OrganizationDataScopeService` 行级数据权限评估引擎（`ALL`/`ORG_AND_SUB`/`ORG_ONLY`/`TEAM`/`SELF` + ACL）
- [ ] 后续路线（D: P1 `alop-asset` 资产与资源层级及整体 V7.0 生产就绪）尚未完成

## Workstream D: P1 Asset & Resource Hierarchy (2026-12-18)

详细实现证据见 [WORKSTREAM-D-ASSET-HIERARCHY.md](../development/implementation/WORKSTREAM-D-ASSET-HIERARCHY.md)。

- [x] `alop-asset-server` 资产 → 空间 → 资源单元层级（`JdbcAssetRepository` + `AssetHierarchyService`，零 `FOR UPDATE` 乐观锁 `DRAFT -> ACTIVE` 提交、整层/分间 `resource_conflict_group` 冲突组扩展、`renovation_order` 时间重叠可用性拦截与严格租户隔离，单测 PASS）
- [x] 公开 V1 REST 控制器补齐（`TenantRbacV1Controller`、`OrganizationV1Controller`、`AssetV1Controller`）
- [x] `alop-reservation-server` 预约防重核心（`ReservationService`：零 `FOR UPDATE`，通过 `resource_schedule_guard` 规范排序乐观 CAS + `resource_occupancy` 时间重叠校验，支持冲突组互斥与取消释放重订，单测 PASS）
- [x] `alop-crm-server` 客户域核心（`CrmCustomerService`：线索/客户创建、无 `FOR UPDATE` 乐观锁客户归属转移与 `customer_ownership_history` 审计，单测 PASS）
- [x] `alop-agreement-server` 合同生命周期核心（`AgreementLifecycleService`：无 `FOR UPDATE` 乐观锁 `DRAFT -> SUBMITTED -> SIGNED -> TERMINATING -> CLOSED` 及幂等 `agreement_sign_process`，单测 PASS）
- [x] 公开 V1 REST 控制器补齐（`ReservationV1Controller`、`CrmV1Controller`、`AgreementV1Controller`）
- [x] `alop-billing-server` 计费账单核心（`BillingService`：可追溯 `bill_item.calculation_trace` 生成与无 `FOR UPDATE` 乐观锁出账 `DRAFT -> ISSUED`，单测 PASS）
- [x] `alop-payment-server` 支付核心（`PaymentService`：幂等创建支付单、回调验签日志 `payment_callback_log`、幂等 `payment_transaction` 与乐观锁状态流转，单测 PASS）
- [x] `alop-finance-server` 财务核销与总账核心（`FinanceAllocationService`：同事务强一致双乐观锁核销 `collection_record` + `receivable` + `payment_allocation` + 借贷平衡 `accounting_entry`/`accounting_line`，单测 PASS）
- [x] Invoice、AP、OwnerSettlement、Tax、Notification、Operations、Search、File、Workflow、Integration、Infra 全部 21 个服务端核心领域、`@Configuration` 装配与 REST 控制器闭环
- [x] 跨服务业务闭环 Saga（`BusinessClosureSagaIT` 5 阶段真实 MySQL + RabbitMQ）及千并发预约压测/回调/核销/开票配额 Docker IT（47/47 PASS）
- [x] 下游统一鉴权/权限闭环：`alop-spring-boot-starter-security`（独立 RS256 JWT + 防伪头清洗）+ `alop-spring-boot-starter-datascope`（`@RequirePermission` + 5 模 `DataScopeSqlBuilder`）+ 前端 `PermissionGuard` 按钮级联动
- [x] 全仓 100% 零 `SELECT ... FOR UPDATE` 悲观锁改造（含 `JdbcOutboxStore` 乐观租约抢占与早期 M0 基线清理）
- [x] Docker Compose 8 容器本地联调栈（`MySQL + Redis + RabbitMQ + Tenant + IAM + Asset + Gateway + Nginx Web`）+ 无头 Chrome 真实点击登录/创建提交资产/切换租户权限显隐实测 PASS
- [x] `asset.yaml`、`reservation.yaml`、`crm.yaml`、`tax.yaml`、`ap.yaml`、`owner-settlement.yaml` 共 24 个缺失契约端点补齐与网关路由对齐，上述 6 域连同 `agreement`/`iam-internal`/`tenant-internal`/`tenant-v2` 合计 10/21 份 OpenAPI 契约达 100% 端点对齐（64/156），全仓 85 模块 406 项单测 PASS
- [x] `billing.yaml`（3）、`invoice.yaml`（4）、`finance.yaml`（9）、`finance-extensions.yaml`（8）与 `payment.yaml`（13）共 37 个缺失契约端点补齐与网关路由对齐，15/21 份 OpenAPI 契约达 100% 端点对齐（101/156），全仓 85 模块 408 项单测 PASS
- [x] `agreement-extensions.yaml`（7）、`utility-parking.yaml`（8）与 `notification.yaml`（13）共 28 个缺失契约端点补齐与网关路由对齐，18/21 份 OpenAPI 契约达 100% 端点对齐（129/156），全仓 85 模块 411 项单测 PASS
- [x] `app-portal.yaml`（24）、`iam.yaml`（2）与 `tenant.yaml`（1）最后 27 个缺失契约端点按“领域自治不跨库”落盘各所属微服务并补齐网关路由与 `alop-miniapp`（`@/` 别名、`Idempotency-Key`、12 个 `/api/app/v1/**` API 模块及 `pages/login/index.vue`），全仓 21 份 OpenAPI 契约达 **156/156（100%）** 端点对齐，全仓 85 模块 418 项单测 PASS
- [x] 补齐 `alop-admin-web` 其余 5 个控制台（CRM/预约、支付/退款、开票/税务、AP/业主结算、通知/平台租户）集成至 11 标签主界面；修复 `alop-gateway` `public-paths` 精确回调路径策略与 `alop-miniapp/src/config/env.ts` H5 同源代理；扩展 12 容器 Docker Compose 联调栈（新增 `alop-crm`/`alop-reservation`/`alop-billing`/`alop-miniapp-h5:5174`）并跑通 HTTP 与无头 Chrome 真机浏览器全链路（`5173` Admin 创审与切租户权限 + `5174` MiniApp 登录与实时房源），容器零残留
- [x] 全仓 21 个 `*-server` + `alop-gateway` 共 **22/22** 个模块补齐 Spring Boot `repackage` 可执行 Fat JAR（对跨模块 IT 引用的 `agreement`/`billing`/`payment`/`reservation` 采用 `<classifier>exec</classifier>` 兼容库 JAR）；新增 `GatewayApplicationYamlPolicyTest` 防回归；`alop-miniapp` 微信小程序包 `build:mp-weixin` 构建通过；全仓 85 模块 `mvn package -B` **427/427** 单测与打包 PASS
- [x] 补齐容器化与编排交付基线：`deployment/Dockerfile.service`、27 容器全量 `deployment/docker-compose/docker-compose.full.yml` 与 `deployment/k8s/*.yaml`（49 份合法清单，含 HPA/Ingress/`PrometheusRule` 告警规则，22/22 服务端口与实际 Fat JAR 路径全量校验通过）
- [x] 安全与部署加固：移除全部 9 个 `/api/app/v1/**` 控制器的不可信 `X-Tenant-Id` 请求头回退（统一强制 `TenantContext` fail-closed）；补齐 `docker-compose.full.yml` 全部 22 个 Java 服务的 PKCS12 SSL Bundle 与 16 库全量初始化脚本 `scripts/generate_full_init_sql.py`；新增 `deployment/k8s/frontends.yaml` 消除 `ingress.yaml` 悬空引用（K8s 清单 53 份 / 24 Service 全量匹配）
- [x] C 端 `/api/app/v1/**` 越权（IDOR）审计与修复：合同/交接、账单、看房/报价、预约、开票、支付共 6 个控制器统一强制按 `actor.userId()` 隔离归属（忽略不可信请求体 `customerId`，越权统一返回 `404`），并补齐 6 组同租户跨客户负面回归测试（全仓 85 模块 **428/428** 单测 PASS）
- [x] P0/P1 安全收口：移除 `AppAuthV1Controller` 未校验 `code` 免密登录绕过（fail-closed `501 OAUTH_PROVIDER_NOT_CONFIGURED`）；补齐 `AppNotificationV1Controller`（`recipient_ref_id`）与 `AppWorkOrderV1Controller`（`customer_id`）同租户跨用户越权隔离；修复 `PaymentLifecycleService` 在 `tenantId <= 0` 时漏加 `tenant_id = ?` 的缺陷（全仓 85 模块 **429/429** 单测 PASS）
- [x] 公开回调与内部租户边界加固：`PaymentCallbackV1Controller` 与 `NotificationCallbackController` 统一改用原始报文 HMAC-SHA256 `X-Callback-Signature` fail-closed 校验（移除对请求体 `signatureValid` 的信任，未配密钥返 `503`、无效签名返 `403`）；`InvoiceService.getDeliveryInstruction`、`InvoiceInternalController`、`TaxInternalController` 移除 `tenantId = 0` 默认放行（全仓 `CONDITIONAL_TENANT_SQL=0`、`RAW_FOR_UPDATE=0`，85 模块 **431/431** 单测 PASS）
- [x] 下游路由前缀与回调/秘钥配置对齐：将 `DownstreamJwtSecurityProperties.protectedPathPrefix` 默认值从 `/api/admin/` 收紧至 `/api/`，修复 10 个 `/api/app/v1/**` 控制器依赖 `alop.tenantContext` 时过滤器未覆盖的运行时缺陷；对齐 `alop-payment` / `alop-notification` / `alop-iam` 的精确 `alop.security.downstream.public-paths` 及 HMAC 回调秘钥环境变量占位；新增 `deployment/k8s/secrets.example.yaml` 并在 `deployment/k8s/services.yaml` 按最小权限绑定 `alop-iam`/`alop-payment`/`alop-notification` 的 `secretKeyRef`；补齐 3 份 YAML 策略回归单测（`PaymentApplicationYamlPolicyTest`、`NotificationApplicationYamlPolicyTest`、`IamApplicationYamlPolicyTest`）及 `DownstreamTenantJwtFilterTest` `/api/app/v1/**` 覆盖测试（85 模块 **435/435** 单测 PASS，冻结 `spec/alop-v7.0/` 零改动）
- [x] K8s DB 秘钥挂载、可复现打包与 12 容器安全/E2E 回归：在 `deployment/k8s/services.yaml` 为全部 21 个 DB 服务补齐 `SPRING_DATASOURCE_USERNAME` / `SPRING_DATASOURCE_PASSWORD` 的 `secretKeyRef`（最小权限隔离）；修复 `alop-iam-server` 与 `alop-tenant-server` 缺少 `<classifier>exec</classifier>` 导致干净 `mvn package` 时 `alop-test-support` 编译失败的问题，并同步更新 `docker-compose.{local,full}.yml` 的 `-exec.jar` 挂载路径（85 模块打包 `BUILD SUCCESS`，`22/22` JAR 路径校验存在）；在 `scripts/start_local_stack.py` 增加 `/api/app/v1/**` 负向安全断言（无密码 `code` 登录 `501`、未鉴权防伪头 `401`、`/api/app/v1/me` `200`、跨租户 `403`）并通过 12 容器 Docker Compose + 无头 Chrome CDP 真机回归（`5173` Admin + `5174` MiniApp H5），容器与卷零残留
- [x] 全量真实 Docker IT 复验与 14 容器 HMAC 回调联调：`scripts/verify_rabbit_mysql_docker.py` 全部 12 类真实 MySQL 8.4 + RabbitMQ 3.13 + Redis 7 集成测试（含 `BusinessClosureSagaIT` 及千并发预约/回调/核销/开票配额）**47/47 PASS**；实机接入 `alop-payment`（`48111`）与 `alop-notification`（`48116`）时捕获并修复 `alop-notification-server` 与 `alop-operations-server` 缺失 `mysql-connector-j` 运行时依赖导致容器启动崩溃的真实缺陷；扩展 `scripts/start_local_stack.py` 使用每次随机临时秘钥校验 HMAC 回调（`payment` 缺签/伪签 `403`、合法签 `404 PAYMENT_RESOURCE_NOT_FOUND`；`notification` 缺签 `403`、合法签 `200`）并通过 14 容器 Docker Compose + 无头 Chrome CDP 全链路回归，容器与卷零残留
- [x] 全量 27/27 服务容器启动冒烟与 20 库初始化脚本补齐：审计并扩展 `scripts/generate_full_init_sql.py` 补齐 `alop_infra`、`alop_workflow`、`alop_operations`（含 `customer_id`）、`alop_file` 4 个非 Flyway 服务库（合计 20 库，冻结 `spec/alop-v7.0/` 零修改）；分两批基于 `docker-compose.full.yml` 实机启动此前未容器化验证的其余 13 个微服务（`organization`/`infra`/`workflow`/`agreement`/`tax`/`finance`/`invoice`/`ap`/`owner-settlement`/`operations`/`search`/`file`/`integration`），全部 `13/13` 达 `running/healthy` 且 `/api/admin/v1/smoke` 返回 fail-closed `401`（连同前述 14 容器 E2E，全仓 **22/22** Java 服务 + 3 中间件 + 2 前端全部完成真实 Docker 启动验证），容器与卷零残留
- [ ] 微信小程序开发者工具真机联调、生产集群实部署与压测、外部 OAuth/HMAC 真实秘钥注入及整体 V7.0 生产发布就绪尚未完成
