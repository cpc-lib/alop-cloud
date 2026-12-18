# alop-tenant-server

ALOP Cloud V7.0 Tenant Core service (`port: 48100`) implementing:

- **TASK-004**: Tenant v2 idempotent creation (`POST /api/platform/v2/tenants`) and asynchronous cross-service provisioning Saga (`CREATING -> ACTIVE` with `tenant_quota`, `tenant_feature`, `tenant_route`, and Outbox events).
- **TASK-002 (Lifecycle & Admission Slice)**: Frozen V1 platform tenant lifecycle REST commands using **zero `SELECT ... FOR UPDATE`** two-phase optimistic CAS + transactional Outbox events, plus the internal mTLS live tenant admission endpoint for `alop-gateway`.

## Implemented Tenant Lifecycle Commands (Frozen V1 Contract)

Exposed via `TenantLifecycleV1Controller` aligned with frozen `spec/alop-v7.0/04-openapi/tenant.yaml`:

- `POST /api/platform/v1/tenants/{tenantId}/suspend` (`ACTIVE -> SUSPENDED`, emits `tenant.tenant.suspended.v1`)
- `POST /api/platform/v1/tenants/{tenantId}/resume` (`SUSPENDED -> ACTIVE`, emits `tenant.tenant.resumed.v1`)
- `POST /api/platform/v1/tenants/{tenantId}/terminate` (`ACTIVE | SUSPENDED | EXPIRED -> TERMINATING`, emits `tenant.tenant.terminating.v1`)
- Application-layer completion command `TenantLifecycleService.finalizeTermination(...)` (`TERMINATING -> TERMINATED`, emits `tenant.tenant.terminated.v1`, guarded by `TenantTerminationReadinessPort`)

### Key Invariants

- **Zero `SELECT ... FOR UPDATE` / `LOCK IN SHARE MODE`**:
  - **Phase 1 (Outside write transaction)**: Lock-free snapshot `SELECT` (`JdbcTenantLifecycleRepository.findById`) + domain state transition check (`Tenant` aggregate) + out-of-transaction `TenantTerminationReadinessPort.check(tenantId)` (for `finalizeTermination`).
  - **Phase 2 (Short local JDBC write transaction)**: Conditional optimistic CAS `UPDATE tenant SET status = ?, version = version + 1, updated_by = ?, updated_at = UTC_TIMESTAMP(3) WHERE id = ? AND status = ? AND version = ?` paired atomically with Outbox enqueue (`JdbcTenantLifecycleEventPublisher`). Any `0`-row CAS miss fails closed with `409 OPTIMISTIC_LOCK_CONFLICT`; any `SQLException`, `RuntimeException`, or `Error` triggers explicit rollback before closing/restoring `autoCommit`.
- **Platform RBAC Enforcement**:
  - Validates `tenantId` (`> 0`) and `ReasonRequest.reason` (non-null, raw length `<= 512`, zero ASCII control characters `< 0x20` or `0x7F`, non-blank after Unicode whitespace/space stripping) before calling IAM.
  - Enforces live platform permission `platform:tenant:suspend` (`spec/alop-v7.0/03-database/flyway/iam/V3__platform_tenant_lifecycle_permissions.sql`) over HTTPS/mTLS via `PlatformAuthorizationClient`.
- **Fail-Closed Termination Readiness Default**:
  - `TenantLifecycleConfiguration` wires `FailClosedTenantTerminationReadinessChecker` via `@ConditionalOnMissingBean(TenantTerminationReadinessPort.class)` so `finalizeTermination` refuses to complete (`409 TENANT_TERMINATION_BLOCKED`) until downstream Asset/Agreement/Billing/Finance/Deposit readiness adapters are explicitly provided.

## Implemented Internal mTLS Admission Endpoint

Exposed via `TenantAdmissionController` per `spec/alop-v7.0/04-openapi/tenant-internal.yaml`:

- `POST /internal/tenant/v1/admission/verify`
- Requires a single positive decimal `X-Selected-Tenant-Id` header (rejects missing, duplicate, non-numeric, or `<= 0` with `400 TENANT_INVALID_REQUEST`).
- Performs a lock-free point read (`JdbcTenantAdmissionRepository.findStatusById`, `SELECT status FROM tenant WHERE id = ?`):
  - `ACTIVE` -> `200 OK` `{ tenantId, status: "ACTIVE", acceptsBusinessTraffic: true }`
  - `CREATING` / `SUSPENDED` / `EXPIRED` / `TERMINATING` / `TERMINATED` -> `403 Forbidden` `{ code: "TENANT_DISABLED" }`
  - Missing tenant -> `404 Not Found` `{ code: "TENANT_NOT_FOUND" }`
  - Unknown/corrupt DB status or JDBC/runtime failure -> `503 Service Unavailable` `{ code: "TENANT_UNAVAILABLE" }` (never leaks SQL or stack details).

## Required Runtime Configuration

Configure via environment variables or external secrets (no certificates or keys are bundled in this repository):

- `ALOP_TENANT_SERVER_SSL_BUNDLE` (default `tenant-server`, paired with `server.ssl.client-auth: need` on port `48100`)
- `ALOP_IAM_BASE_URL` (`https://...`)
- `ALOP_IAM_CLIENT_SSL_BUNDLE`
- `ALOP_IAM_PLATFORM_AUTH_TIMEOUT` (default `500ms`)
- `ALOP_TENANT_WORKER_ID`
- `ALOP_TENANT_PROVISIONING_ROUTE_TYPE`
- `ALOP_TENANT_PROVISIONING_DATASOURCE_KEY`
- `ALOP_TENANT_PROVISIONING_REGION`
- `ALOP_TENANT_PROVISIONING_NAMESPACE_PREFIX`

## Deployment Security Boundary & Remaining Gaps

- **Per-path mTLS principal separation on `:48100`**: Both `/internal/tenant/v1/admission/verify` (intended exclusively for `alop-gateway`) and `/api/platform/**` currently share `server.ssl.client-auth: need` + one `server.ssl.bundle`. Production deployments MUST enforce per-path X.509 client principal/SAN authorization (via service mesh SPIFFE policy or Spring Security X.509 filter) and block external network access to `/internal/**`.
- **Outside this slice**: Full `TASK-002` completion (package/quota/feature/config/route/branding/support-session CRUD APIs, automated `ACTIVE -> EXPIRED` scheduler, real cross-domain `TenantTerminationReadinessPort` adapters, and `finalizeTermination` operational trigger), production certificate provisioning, observability metrics/tracing, and overall ALOP Cloud V7.0 production readiness.
