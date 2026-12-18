# TASK-002 Tenant Core 生命周期操作与租户状态准入设计

**状态：已批准**

**范围：TASK-002 Tenant Core 生命周期与 Gateway 租户状态准入切片（路线顺序 A → B → C → D 中的 A）**

**日期：2026-12-18**

---

## 1. 意图与背景

目前 ALOP Cloud V7.0 已完成：
- `TASK-004`：Tenant v2 幂等创建与跨服务初始化 Saga（`CREATING -> ACTIVE`）。
- `TASK-003`：IAM 独立平台授权（`POST /internal/iam/v1/platform/authorize`）。
- `TASK-001` 安全桥接切片：Gateway 本地 RS256 验签 + IAM 实时 Membership 核验（`POST /internal/iam/v1/membership/verify`）与 mTLS 握手证据。

当前缺口有两处：
1. `Tenant` 聚合虽已内置 `suspend` / `resume` / `requestTermination` / `finalizeTermination` 纯领域状态机，但尚无应用层编排、Outbox 生命周期事件与冻结 V1 平台 REST 边界（[tenant.yaml](../../../spec/alop-v7.0/04-openapi/tenant.yaml) 中的 `suspend` / `resume` / `terminate`）。
2. Gateway 目前仅验证用户与 Membership 在 IAM 中为 `ACTIVE`，尚未验证目标租户在 `alop-tenant` 中的生命周期状态，导致被挂起（`SUSPENDED`）、过期（`EXPIRED`）或注销中/已注销（`TERMINATING`/`TERMINATED`）的租户仍可能通过网关准入。

本切片在不触碰任何冻结 V1 DDL、公开 V1 OpenAPI 或既有未提交基线文件的前提下，补齐 **无 `SELECT ... FOR UPDATE` 的纯乐观锁 Tenant 生命周期操作闭环** 与 **Gateway 实时租户状态 fail-closed 准入闭环**。

---

## 2. 目标、非目标与反目标

### 2.1 目标（Goals）
1. **平台租户生命周期操作闭环（`alop-tenant-server`，全程零 `SELECT ... FOR UPDATE`）**：
   - 实现冻结 [tenant.yaml](../../../spec/alop-v7.0/04-openapi/tenant.yaml) 的三个平台命令接口：
     - `POST /api/platform/v1/tenants/{tenantId}/suspend`
     - `POST /api/platform/v1/tenants/{tenantId}/resume`
     - `POST /api/platform/v1/tenants/{tenantId}/terminate`
   - 接入已有 `PlatformAuthorizationPort`（`IamPlatformAuthorizationClient`）校验 `platform:tenant:suspend` 权限；通过新增 `iam/V3__platform_tenant_lifecycle_permissions.sql` 在 IAM 平台权限目录中补齐该权限码（不绑定任何默认用户）。
   - 采用 **两段式无悲观锁编排**：
     1. **事务外只读快照 + 领域校验 + 外部前置检查**：普通 `SELECT` 读取当前 `Tenant` 快照（绝不使用 `FOR UPDATE`），在内存中执行领域状态机校验及 `TenantTerminationReadinessPort.check(tenantId)`，**绝不跨读校验或外部调用持有数据库事务或行锁**。
     2. **极短本地写事务（条件乐观 CAS + 同事务 Outbox）**：开启本地 JDBC 事务，仅执行两条原子写语句：
        - 条件乐观锁更新：`UPDATE tenant SET status = ?, version = version + 1, updated_by = ?, updated_at = UTC_TIMESTAMP(3) WHERE id = ? AND status = ? AND version = ?`（影响行数不为 `1` 时立即回滚并抛出 `409 OPTIMISTIC_LOCK_CONFLICT`）；
        - 仅在 `UPDATE` 命中 1 行后，在同一 JDBC 连接上写入版本化 Outbox 生命周期事件并提交。
   - `POST /terminate` 原子推进至 `TERMINATING`（立即阻断业务流量）；`finalizeTermination` 通过 `TenantTerminationReadinessPort` 保留显式扩展点，生产默认 fail-closed 返回 `blocked()`（`409 TENANT_TERMINATION_BLOCKED`），直至下游支付/退款/发票/对账闭环检查器就绪。
   - 同步更新 `spec/alop-v7.0/02-domain/tenant/DOMAIN-SPEC.md` 第 9 节，将生命周期并发控制口径正式对齐为“无 `SELECT ... FOR UPDATE` 的条件乐观 CAS（`id + expected status + expected version`）”。
2. **Gateway 实时租户状态准入闭环（`alop-tenant-api` + `alop-tenant-server` + `alop-gateway`）**：
   - 冻结内部 mTLS 契约 `spec/alop-v7.0/04-openapi/tenant-internal.yaml`：`POST /internal/tenant/v1/admission/verify`（`gatewayMtls`），并登记至 `API-CATALOG.yaml` 与 `TRACEABILITY-MATRIX.csv`。
   - `alop-tenant-server` 实时普通只读查询自有 `tenant` 表（零锁、零缓存），仅在租户存在且为 `ACTIVE` 时返回 `200`；非 `ACTIVE` 返回 `403 TENANT_DISABLED`；不存在返回 `404 TENANT_NOT_FOUND`；异常返回 `503 TENANT_UNAVAILABLE`。
   - `alop-gateway` 新增 `GatewayTenantAdmissionAuthority` SPI 与 `TenantAdmissionClient`（mTLS、500ms 默认超时、128 默认最大在途并发、16KB 响应上限、禁重定向、`HTTPS` 主机名校验、零重试、零正向缓存、`@Qualifier("tenantAdmissionWebClient")`），在 `GatewayJwtTenantFilter` 中与 IAM Membership 核验**并行发起**，并在结果裁决时严格保持 **IAM `401`/`403`/`503` 优先于 Tenant `403 TENANT_DISABLED`**，防止向未授权调用方暴露租户挂起状态。
   - 支持精确配置的回调/结算路径豁免（`alop.security.tenant.bypass-paths`，默认空集，禁止通配符与相对路径），豁免路径仍强制执行完整 JWT + IAM 核验，仅跳过租户 `ACTIVE` 拦截（满足 [DOMAIN-SPEC.md](../../../spec/alop-v7.0/02-domain/tenant/DOMAIN-SPEC.md) 第 8 节）。
3. **可重复端到端证据**：
   - `alop-gateway` 新增临时 `keytool` 证书真实 mTLS 握手测试（`GatewayTenantMtlsHandshakeTest`，正向 `CN=alop-gateway` + 反向无客户端证书 fail-closed `503`）。
   - `alop-test-support` 新增真实 MySQL 8.4 + RS256 RSA JWT 跨服务集成测试（`IntegrationTenantLifecycleAndAdmissionIT`），纳入 `scripts/verify_rabbit_mysql_docker.py`，覆盖 `suspend -> 立即阻断 -> resume -> 立即恢复 -> terminate -> TERMINATING 立即阻断`、多线程并发乐观锁冲突（精确 1 次成功 + 1 条 Outbox，其余返回 `409 OPTIMISTIC_LOCK_CONFLICT` 且零多余 Outbox）、无权限拒绝、租户 A/B 隔离与 Outbox 原子回滚。

### 2.2 非目标（Non-Goals）
- `UpdateTenantRoute`、`ChangeTenantPackage`、`GetTenant` / `ListTenants` / `GetTenantUsage`、`SupportSession`、`TenantBranding`、`TenantConfig`、`TenantExpiry` 定时任务。
- 支付/退款/发票/对账/留存等下游注销前置检查实现（属于后续业务域）。
- 账号登录、Token 签发与 JWKS 发布（属于路线 B）。
- 租户内用户/角色/组织/DataScope/ResourceACL（属于路线 C）。
- 指标埋点、分布式追踪与生产证书自动签发。

### 2.3 反目标（Anti-Goals）
- **禁止**在本切片任何生产 SQL 或仓储接口中出现 `SELECT ... FOR UPDATE`（或其他悲观行锁读语法）。
- **禁止**修改冻结 V1 DDL（`iam/V1__init.sql`、`tenant/V1__init.sql`、`integration/V1__init.sql`）、冻结公开 OpenAPI（`tenant.yaml`、`iam.yaml`）、冻结 `permissions.yaml` 或任何既有未提交基线文件（包括 `CommonErrors.java`、`TenantRepository.java`、`TenantStatus.java`、`TenantTerminationReadiness.java`、`alop-test-support/pom.xml` 等）。
- **禁止**在 `alop-iam` 或 `alop-gateway` 中跨库读取 `tenant` 表。
- **禁止**对租户 `ACTIVE` 准入结果做正向缓存或自动重试。
- **禁止**在未通过闭环就绪校验时将租户直接推进到 `TERMINATED`。

---

## 3. 约束条件

1. **V7.0 冻结契约与并发策略对齐**：
   - `POST /api/platform/v1/tenants/{tenantId}/{suspend,resume,terminate}` 的路径、请求体（`ReasonRequest { reason: string, maxLength: 512 }`）与响应包装（`ApiResponse { code, message, traceId, data }`）必须严格符合冻结的 [tenant.yaml](../../../spec/alop-v7.0/04-openapi/tenant.yaml)。
   - `tenant/V1__init.sql` 已包含 `status`、`version`、`updated_by`、`updated_at` 字段，本切片**无需新增 Tenant 表结构迁移**。
   - 仅需在 IAM 侧新增增量迁移 `iam/V3__platform_tenant_lifecycle_permissions.sql`（不修改 `V1`/`V2`）。
   - `TRANSACTION-LOCK-MATRIX.yaml` 未对 Tenant 生命周期规定 `FOR UPDATE`；仅受追踪文档 `spec/alop-v7.0/02-domain/tenant/DOMAIN-SPEC.md` 第 9 节原提及 `FOR UPDATE`，本切片按架构决策将其显式演进为 **无 `SELECT ... FOR UPDATE` 的条件乐观 CAS（`WHERE id = ? AND status = ? AND version = ?`）**，保留原子性并消除悲观锁持有与死锁风险。
2. **错误码边界**：
   - 不修改未提交的基线 `CommonErrors.java`（其中已包含 `TENANT_DISABLED (403)`、`TENANT_INVALID_STATE (409)`、`TENANT_TERMINATION_BLOCKED (409)`、`OPTIMISTIC_LOCK_CONFLICT (409, retryable=true)`、`TENANT_ACCESS_DENIED (403)`、`TENANT_CONTEXT_REQUIRED (401)`）。
   - 在 `spec/alop-v7.0/10-registries/error-codes.yaml`（`tenant` 分节）新增两项非破坏错误码，并在 `alop-tenant-server` 内由受追踪类 `TenantLifecycleErrors` 持有：
     - `TENANT_NOT_FOUND`：`http: 404, retryable: false, message: 租户不存在`
     - `TENANT_UNAVAILABLE`：`http: 503, retryable: true, message: 租户服务或其依赖暂不可用`
3. **服务边界与 mTLS**：
   - `alop-tenant-server` 拥有 `tenant` 表并强制 `server.ssl.client-auth: need` 与 `server.ssl.bundle: ${ALOP_TENANT_SERVER_SSL_BUNDLE:tenant-server}`；不提交任何证书或私钥。
   - **部署期主体隔离边界**：`/internal/tenant/v1/admission/verify`（仅允许 `alop-gateway`）与 `/api/platform/**`（平台调用方/入口）共享 `alop-tenant-server` 端口 `48100` 和单个 `server.ssl.bundle`；生产在共享信任库下暴露前，须通过 Spring Security X.509 按路径主体规则或服务网格 SPIFFE 策略实施路径级客户端证书隔离（与 TASK-001 IAM 端口边界一致）。

---

## 4. 架构方案选型（Approaches）

### 4.1 Gateway 租户状态准入方案
1. **方案 1（已采纳）：Gateway 并行直连 IAM + Tenant 内部 mTLS 准入接口**
   - `alop-tenant-server` 暴露 `POST /internal/tenant/v1/admission/verify`，普通只读查询自有 `tenant` 表。
   - `GatewayJwtTenantFilter` 在本地 RS256 JWT 验证通过后并行发起 IAM Membership 核验与 Tenant 准入核验（均为 mTLS、500ms 超时、128 有界并发、零重试、零正向缓存）。
   - **收益**：严格零跨库读、强一致毫秒级生效、故障域与 IAM 隔离、延迟为 `max(T_iam, T_tenant)`、回调/结算路径豁免自然归属网关。
2. **方案 2（否决）：异步 Outbox/MQ 事件同步到本地副本** — 存在挂起/注销放行窗口与副本对账复杂度。
3. **方案 3（否决）：Gateway → IAM → Tenant 串行代调** — 叠加两跳延迟并耦合 IAM/Tenant 故障域与路由策略。

### 4.2 Tenant 生命周期并发控制方案
1. **纯乐观 CAS（已采纳，零 `SELECT ... FOR UPDATE`）**：
   - 事务外快照读 `Tenant` + 内存领域状态机校验 + 事务外 `readinessPort.check`；随后进入极短写事务，仅凭条件更新 `WHERE id = ? AND status = ? AND version = ?` 实现原子 CAS，命中 1 行再写 Outbox 并提交；命中 0 行立即回滚返回可重试的 `409 OPTIMISTIC_LOCK_CONFLICT`。
   - **收益**：零读锁争用、绝不跨外部 I/O 持锁、在 MySQL `REPEATABLE READ` 下利用 `UPDATE` 当前读（current read）天然保证并发互斥与精确单次 Outbox 发射、无死锁风险。
2. **悲观行锁 `SELECT ... FOR UPDATE`（已明确否决）**：
   - 会放大锁持有窗口并在后续接入外部注销就绪检查时构成长事务持锁隐患，已按架构要求彻底移除。

---

## 5. 详细设计

### 5.1 契约与迁移变更

#### 5.1.1 IAM 增量迁移：`spec/alop-v7.0/03-database/flyway/iam/V3__platform_tenant_lifecycle_permissions.sql`
- 确定性插入平台权限目录项与平台操作员角色绑定（**零默认用户绑定**，`platform_user_role` 保持为空）：
  - `platform_permission`: `(700000000002, 'platform:tenant:suspend', 'Suspend, resume, or terminate tenant', 'platform', 'ACTIVE')`
  - `platform_role_permission`: `(700000000001, 700000000002)`（关联 `V2` 已创建的 `PLATFORM_TENANT_OPERATOR` 角色）
- 同步将 `iam/V3__platform_tenant_lifecycle_permissions.sql` 加入 `scripts/verify_rabbit_mysql_docker.py` 的 `alop_schema_it` 与 `alop_iam_it` 迁移序列。

#### 5.1.2 内部 OpenAPI 契约：`spec/alop-v7.0/04-openapi/tenant-internal.yaml`
- 定义 `POST /internal/tenant/v1/admission/verify`（`operationId: verifyTenantAdmissionForGateway`，`security: [gatewayMtls: []]`）：
  - 请求头：`X-Selected-Tenant-Id`（必填，正整数 `int64 >= 1`），无请求体。
  - `200`: `TenantAdmissionResponse { tenantId: int64, status: string (enum ACTIVE), acceptsBusinessTraffic: boolean }`
  - `400`: `TenantAdmissionError { code: string }`（`TENANT_INVALID_REQUEST`）
  - `403`: `TenantAdmissionError { code: string }`（`TENANT_DISABLED`）
  - `404`: `TenantAdmissionError { code: string }`（`TENANT_NOT_FOUND`）
  - `503`: `TenantAdmissionError { code: string }`（`TENANT_UNAVAILABLE`）
- 登记至 `spec/alop-v7.0/11-codegen/API-CATALOG.yaml` 与 `spec/alop-v7.0/11-codegen/TRACEABILITY-MATRIX.csv`（新增行 `TENANT-LIFECYCLE-ADMISSION-001`）。

#### 5.1.3 生命周期领域事件契约（Outbox）
在 `spec/alop-v7.0/05-events/event-registry.yaml` 与 `spec/alop-v7.0/05-events/schemas/` 注册 4 个版本化事件（与 `tenant.tenant.created.v1` 信封结构一致，`producer: alop-tenant`，`consumers: []`，`delivery: at-least-once`，`consumerIdempotency: Inbox`）：
- `tenant.tenant.suspended.v1`（`tenant-suspended-v1.schema.json`）
- `tenant.tenant.resumed.v1`（`tenant-resumed-v1.schema.json`）
- `tenant.tenant.terminating.v1`（`tenant-terminating-v1.schema.json`）
- `tenant.tenant.terminated.v1`（`tenant-terminated-v1.schema.json`）

信封字段：`eventId`、`eventType`、`eventVersion ("1.0")`、`aggregateType ("Tenant")`、`aggregateId`（正整数字符串）、`aggregateVersion`（变更后的 `tenant.version()`）、`tenantId`（正整数字符串）、`traceId`、`correlationId`（可为 `null`）、`occurredAt`（ISO-8601 UTC）、`data`：
- `data` 必填字段（`additionalProperties: false`）：
  - `tenantId`（`^[1-9][0-9]*$`）
  - `tenantCode`（非空字符串）
  - `previousStatus`（原状态枚举）
  - `currentStatus`（目标状态枚举）
  - `actorUserId`（正整数 `>= 1`）
  - `reason`（`1..512` 字符）

### 5.2 `alop-tenant` 无悲观锁生命周期命令与持久化

1. **受追踪持久化端口 `TenantLifecycleRepository` + `JdbcTenantLifecycleRepository`**（不修改未提交的 `TenantRepository.java`，且不暴露任何 `FOR UPDATE` 方法）：
   - `Optional<Tenant> findById(Connection connection, long tenantId) throws SQLException`：普通只读查询：
     ```sql
     SELECT id, tenant_create_request_id, tenant_code, tenant_name, tenant_type, status,
            package_id, timezone, currency, version
       FROM tenant
      WHERE id = ?
     ```
     绝不追加 `FOR UPDATE` 或 `LOCK IN SHARE MODE`。
   - `void compareAndUpdateLifecycle(Connection connection, Tenant tenant, TenantStatus expectedStatus, long expectedVersion, long updatedBy) throws SQLException`：要求 `autoCommit == false`、`expectedStatus != null`、`expectedVersion >= 0`、`updatedBy > 0`、`tenant.version() == expectedVersion + 1`，执行原子乐观 CAS：
     ```sql
     UPDATE tenant
        SET status = ?, version = version + 1, updated_by = ?, updated_at = UTC_TIMESTAMP(3)
      WHERE id = ? AND status = ? AND version = ?
     ```
     影响行数不为 `1` 时立即抛出 `BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT)`。
2. **注销闭环检查端口 `TenantTerminationReadinessPort`**：
   - `TenantTerminationReadiness check(long tenantId)`；
   - 默认生产 Bean `FailClosedTenantTerminationReadinessChecker` 始终返回 `TenantTerminationReadiness.blocked()`，确保在下游闭环检查器未接入前无法绕过保护进入 `TERMINATED`。
3. **Outbox 发布端口 `TenantLifecycleEventPublisher` + `JdbcTenantLifecycleEventPublisher`**：
   - 在写事务持有的同一 JDBC `Connection` 上调用 `JdbcOutboxStore.enqueue(...)`，写入符合对应 JSON Schema 的事件信封（`serviceName = "alop-tenant"`、`aggregateType = "Tenant"`、`aggregateVersion = tenant.version()`）。
4. **应用服务 `TenantLifecycleService`（两段式无悲观锁编排）**：
   - 提供四个显式命令方法，均接收 `(long tenantId, long actorUserId, String reason, String traceId)`：
     - `suspend(...)`：`ACTIVE -> SUSPENDED` + `tenant.tenant.suspended.v1`
     - `resume(...)`：`SUSPENDED -> ACTIVE` + `tenant.tenant.resumed.v1`
     - `requestTermination(...)`：`ACTIVE|SUSPENDED|EXPIRED -> TERMINATING` + `tenant.tenant.terminating.v1`
     - `finalizeTermination(...)`：`TERMINATING -> TERMINATED`（受 `readinessPort.check(tenantId)` 门控）+ `tenant.tenant.terminated.v1`
   - 执行步骤：
     1. **前置参数校验（零 DB 连接）**：校验 `tenantId > 0`、`actorUserId > 0`、`reason` 去首尾空白后 `1..512` 字符且不含控制字符（`< 0x20` 或 `0x7F`）、`traceId` 非空（否则抛 `TenantCreateErrors.TENANT_INVALID_REQUEST`）。
     2. **阶段一 — 事务外快照读与领域/就绪预检（零行锁、零长事务）**：
        - 使用自动提交短连接执行 `findById` 读取快照（不存在抛 `TenantLifecycleErrors.TENANT_NOT_FOUND`）；
        - 记录 `previousStatus = tenant.status()` 与 `expectedVersion = tenant.version()`；
        - 若为 `finalizeTermination`，先校验 `previousStatus == TenantStatus.TERMINATING`（否则直接抛 `CommonErrors.TENANT_INVALID_STATE`，不调用就绪检查器），再在**无任何 DB 事务上下文**下调用 `readiness = readinessPort.check(tenantId)`；
        - 在内存中调用 `Tenant` 聚合显式命令（`suspend()` / `resume()` / `requestTermination()` / `finalizeTermination(readiness)`）；非法状态抛 `CommonErrors.TENANT_INVALID_STATE`，未就绪抛 `CommonErrors.TENANT_TERMINATION_BLOCKED`（此时尚未开启写事务）。
     3. **阶段二 — 极短本地写事务（CAS 更新 + Outbox 同事务提交）**：
        - 打开写连接并关闭 `autoCommit`；
        - 调用 `compareAndUpdateLifecycle(connection, tenant, previousStatus, expectedVersion, actorUserId)`：若期间被并发修改，影响行数为 `0`，立即回滚并抛 `CommonErrors.OPTIMISTIC_LOCK_CONFLICT`（绝不写入 Outbox）；
        - 仅在 CAS 命中 1 行后调用 `eventPublisher.publish(connection, tenant, previousStatus, actorUserId, normalizedReason, traceId)`；
        - 执行 `connection.commit()`；任何 `SQLException` / `RuntimeException` 均完整 `rollback()`，不留孤儿 Outbox 记录或状态偏移。
   - **并发语义说明**：若两次相同请求（如两次并发 `suspend`）同时读到 `ACTIVE / v=1`，恰好 1 次 CAS 命中提交 `SUSPENDED / v=2` 并写 1 条 Outbox，另 1 次返回 `409 OPTIMISTIC_LOCK_CONFLICT`（`retryable: true`）；客户端若随后重试，阶段一读到最新 `SUSPENDED` 状态将返回 `409 TENANT_INVALID_STATE`。全程无 `SELECT ... FOR UPDATE`，无失落更新、无重复事件。
5. **冻结 V1 平台 REST 控制器 `TenantLifecycleV1Controller`**：
   - 映射 [tenant.yaml](../../../spec/alop-v7.0/04-openapi/tenant.yaml) 冻结路径：
     - `POST /api/platform/v1/tenants/{tenantId}/suspend`
     - `POST /api/platform/v1/tenants/{tenantId}/resume`
     - `POST /api/platform/v1/tenants/{tenantId}/terminate`
   - 流程：
     1. 生成 `traceId`（UUID）；
     2. 校验 `tenantId > 0` 与请求体 `ReasonRequest`（非空、`reason` 去空白后 `1..512` 字符且不含控制字符）；不可读 JSON 或参数非法直接返回 `400 TENANT_INVALID_REQUEST`（不调用 IAM）；
     3. 调用 `PlatformAuthorizationPort.authorize(authorization, "platform:tenant:suspend")`；若捕获 `TENANT_CREATE_NOT_READY` 或 `SQLException` / 未预期 `RuntimeException`，对外收敛为 `503 TENANT_UNAVAILABLE`（`ApiResponse` 格式 `{ code, message, traceId }`），绝不泄露 Token 或 SQL；
     4. 调用 `TenantLifecycleService` 对应方法（`/terminate` 调用 `requestTermination`），返回 `200 OK`：`{ "code": "OK", "message": "success", "traceId": "...", "data": { "tenantId": ..., "status": "...", "version": ... } }`；
     5. 映射 `BusinessException` 至对应 HTTP 状态码（`400`/`403`/`404`/`409`/`503`）与稳定 `code`、`message`、`traceId`。

### 5.3 `alop-tenant` 内部 mTLS 租户准入端点

1. **`alop-tenant-api` DTO**：
   - `TenantAdmissionResponse`（`long tenantId`, `String status`, `boolean acceptsBusinessTraffic`）
   - `TenantAdmissionError`（`String code`）
2. **只读仓储 `TenantAdmissionRepository` + `JdbcTenantAdmissionRepository`**：
   - `Optional<TenantStatus> findStatusById(long tenantId) throws SQLException`：普通参数化只读查询 `SELECT status FROM tenant WHERE id = ?`（无任何锁），未知枚举值抛出 `SQLException`（由上层 fail-closed 为 `503`）。
3. **内部控制器 `TenantAdmissionController`**：
   - `POST /internal/tenant/v1/admission/verify`（`produces = application/json`）：
   - 读取 `HttpHeaders` 中的 `X-Selected-Tenant-Id`：必须仅出现 1 次且匹配 `^[1-9][0-9]*$` 并可解析为正 `long`，否则返回 `400 TenantAdmissionError("TENANT_INVALID_REQUEST")`；
   - 查询实时状态：
     - 不存在 → `404 TenantAdmissionError("TENANT_NOT_FOUND")`；
     - 状态为 `ACTIVE` → `200 TenantAdmissionResponse(tenantId, "ACTIVE", true)`；
     - 状态为 `CREATING`/`SUSPENDED`/`EXPIRED`/`TERMINATING`/`TERMINATED` → `403 TenantAdmissionError("TENANT_DISABLED")`；
     - `SQLException` 或未预期 `RuntimeException` → `503 TenantAdmissionError("TENANT_UNAVAILABLE")`（不泄露内部异常信息）。
4. **配置更新**：
   - `alop-tenant-server/src/main/resources/application.yml` 增加：
     ```yaml
     server:
       ssl:
         client-auth: need
         bundle: ${ALOP_TENANT_SERVER_SSL_BUNDLE:tenant-server}
     ```
   - `TenantLifecycleConfiguration` 注册 `JdbcTenantLifecycleRepository`、`JdbcTenantLifecycleEventPublisher`、`FailClosedTenantTerminationReadinessChecker`、`TenantLifecycleService`、`JdbcTenantAdmissionRepository`、`TenantAdmissionController`、`TenantLifecycleV1Controller`。

### 5.4 `alop-gateway` 并行租户状态准入

1. **新增 SPI 与异常**：
   - `GatewayTenantAdmissionAuthority`：`@FunctionalInterface Mono<Void> verifyActive(long selectedTenantId);`
   - `GatewayTenantUnavailableException`（映射为 `503 {"code":"TENANT_UNAVAILABLE"}`）。
2. **配置属性 `TenantAdmissionClientProperties`（`@ConfigurationProperties("alop.security.tenant")`）**：
   - `baseUrl`（必填，严格 `https://`、非空 host、无 userInfo/query/fragment、仅空路径或 `/`）
   - `sslBundle`（必填，非空非占位符）
   - `verifyTimeout`（默认 `500ms`，范围 `1ms..5s`）
   - `maxInFlight`（默认 `128`，范围 `1..1024`）
   - `bypassPaths`（默认 `[]`，复用 `GatewayAuthRoutePolicy` 精确归一化路径校验规则，禁止 `*`/`?`/`#`/`%`/`\`/`//`/`.`/`..`）
3. **客户端 `TenantAdmissionClient`**：
   - 依赖 `@Qualifier("tenantAdmissionWebClient") WebClient`（独立 JDK `HttpClient` + `SslBundles` + `SSLParameters.setEndpointIdentificationAlgorithm("HTTPS")` + `Redirect.NEVER` + `16KB` codec 上限）。
   - `AtomicInteger` CAS 在途并发许可 + `AtomicBoolean` 单次释放（覆盖正常完成、异常、超时、订阅取消与同步抛出），超限时立即返回 `GatewayTenantUnavailableException` 不发 HTTP。
   - 发送 `POST /internal/tenant/v1/admission/verify` + `X-Selected-Tenant-Id: <selectedTenantId>`（无请求体，不转发 `Authorization` 头）。
   - 响应状态映射（先检查状态码，非 200 调用 `releaseBody().onErrorComplete()`）：
     - `200`：解析 `TenantAdmissionResponse`，必须满足 `tenantId == selectedTenantId && "ACTIVE".equals(status) && acceptsBusinessTraffic`，否则 fail-closed 为 `GatewayTenantUnavailableException`；
     - `403` / `404`：映射为 `BusinessException(CommonErrors.TENANT_DISABLED)`（对外统一返回 `403 TENANT_DISABLED`，不暴露租户 ID 是否存在）；
     - 其余状态 / 超时 / 传输与 TLS 握手异常 / JSON 解析异常：映射为 `GatewayTenantUnavailableException`；
     - **零重试、零正向缓存**。
4. **`GatewayJwtTenantFilter` 并行编排与安全优先序**：
   - 保持对所有请求先清理伪造身份头（`X-User-Id`、`X-Membership-Id`、`X-Alop-*`）与既有 `TENANT_CONTEXT_ATTRIBUTE`。
   - 公开路径（`routePolicy.isPublic(rawPath)` 且 `rawPath.equals(appPath)`）：跳过 IAM 与 Tenant 校验。
   - 受保护路径：
     1. 校验单值 `Bearer` Token 与正整数 `X-Tenant-Id`，本地解码并校验 RS256 JWT 及 `tokenTenantId == selectedTenantId`（失败则直接 401/403，**不调用 IAM 也不调用 Tenant**）；
     2. 若命中 `tenantBypassPolicy.isPublic(rawPath)`（精确配置的回调/结算路径）：仅调用 `membershipAuthority.verify(jwt, selectedTenantId)`；
     3. 否则：并行执行 `Mono.zip(capture(iamVerify), capture(tenantVerify))`，按**确定性安全优先级**裁决：
        - 第一优先级：IAM 失败（`401 TENANT_CONTEXT_REQUIRED` > `403 TENANT_ACCESS_DENIED` > `503 IAM_UNAVAILABLE`）；
        - 第二优先级：IAM 校验通过且 `TenantContext` 与 JWT 声明一致后，再检查 Tenant 准入结果（`403 TENANT_DISABLED` / `503 TENANT_UNAVAILABLE`）；
        - 双通过：仅写入 `exchange.getAttributes().put(TENANT_CONTEXT_ATTRIBUTE, verified)` 后执行 `chain.filter(sanitizedExchange)`（下游异常继续原样透传）。
   - `GatewayTenantSecurityConfiguration` 强制绑定 `TenantAdmissionClientProperties` 与 `GatewayTenantAdmissionAuthority`（缺少配置或未注册 SSL bundle 启动 fail-fast 拒绝），并允许原有单元测试通过显式构造传入 `GatewayTenantAdmissionAuthority` 桩对象。

---

## 6. 留给实施者的空间

- 具体包名分层沿用 `alop-tenant-server` 与 `alop-gateway` 既有结构（`application.command` / `application.service` / `application.port` / `application.error` / `infrastructure.persistence.repository` / `infrastructure.messaging` / `infrastructure.config` / `interfaces.rest` / `interfaces.internal`）。
- 单元测试中 `GatewayJwtTenantFilter` 的重载构造或工厂可按最小兼容改动组织，但生产配置类必须强制注入真实的 `GatewayTenantAdmissionAuthority`（不得提供放行默认桩）。
- `IntegrationTenantLifecycleAndAdmissionIT` 可复用 `IntegrationIamPlatformAuthorizationIT` 与 `IntegrationIamMembershipIT` 的 MySQL 8.4 + RS256 密钥与本地 `HttpServer` 样式（不修改未提交基线 `alop-test-support/pom.xml`）。

---

## 7. 验收门禁与完成定义

必须以**本轮新鲜命令输出**验证以下全部门禁：
1. `mvn -f backend/pom.xml -pl alop-gateway,alop-iam/alop-iam-server,alop-tenant/alop-tenant-server -am test -B` 全绿（含 `GatewayTenantMtlsHandshakeTest` 真实 mTLS 握手正/反向用例与 `GatewayIamMtlsHandshakeTest`）。
2. `python scripts/verify_rabbit_mysql_docker.py` 全绿（含 `IntegrationTenantLifecycleAndAdmissionIT`，验证并发 CAS 仅 1 次成功 + 其余 `OPTIMISTIC_LOCK_CONFLICT` 且无多余 Outbox、`iam/V3` 迁移成功、临时容器零残留）。
3. `python scripts/validate_project.py`、`python -m unittest scripts/test_tenant_provisioning_events.py`（扩充覆盖 4 个新生命周期事件 Schema）、YAML/CSV 校验、`git diff --check` 全绿。
4. 冻结文件（3 份 V1 DDL、`iam.yaml`、`tenant.yaml`、`permissions.yaml`）字节级零变更，既有未提交基线文件零触碰，本切片新增代码中零 `FOR UPDATE`，仓库无临时证书残留。
5. 实施报告与 `PROGRESS.md` 如实记录本切片完成范围及未完成项（仍不宣称 `TASK-002` 全量或 V7.0 生产就绪）。
