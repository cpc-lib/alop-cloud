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

## Not Yet Implemented

- [ ] Tenant / IAM production code
- [ ] Asset / Reservation business logic
- [ ] CRM
- [ ] Agreement / Workflow
- [ ] Billing / Utility / Tax
- [ ] Payment / Refund
- [ ] Finance / Deposit / Reconciliation
- [ ] Invoice
- [ ] AP / Owner Settlement
- [ ] Operations / Notification / Search
- [ ] React production pages
- [ ] UniApp production pages
- [ ] Full Outbox / Inbox / Saga
- [ ] Production observability
- [ ] Sharding / performance / security hardening
- [ ] Production Release

## Current Truth

```text
SPEC                     READY
ARCHITECTURE              READY
PROJECT SKELETON          READY
BUSINESS IMPLEMENTATION   IN PROGRESS (TASK-004 Tenant v2 Provisioning Saga verified; other domains not started)
FRONTEND IMPLEMENTATION   SKELETON ONLY
PRODUCTION                NOT READY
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
