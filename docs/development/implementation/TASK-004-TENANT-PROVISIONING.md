# TASK-004: Tenant v2 Provisioning Saga Implementation Report

## Summary

Implemented the approved Tenant v2 Outbox/Inbox provisioning Saga defined in `docs/superpowers/specs/2026-10-27-tenant-provisioning-design.md` and `docs/superpowers/plans/2026-10-27-tenant-provisioning.md`:

- **Trusted internal event execution (Task 1, `48b5f7b`..`7d828d5`)**: Added `InternalEventContext` and controlled Outbox/Inbox/Rabbit delivery execution paths without fabricating tenant memberships.
- **Provisioning event contracts (Task 2, `b476d12`..`cf96f0c`)**: Registered four V7.0 event schemas (`tenant.provisioning.requested.v1`, `iam.tenant.provisioning.completed.v1`, `iam.tenant.provisioning.failed.v1`, `tenant.tenant.created.v1`) in `event-registry.yaml`, `registry.md`, and `EVENT-PRODUCER-CONSUMER-MATRIX.yaml` with automated schema/contract tests.
- **Tenant create transaction & request Outbox (Task 3, `3ad721c`..`375213e`)**: Extended `CreateTenantCommand`, `Tenant`, `JdbcTenantRepository`, and `CreateTenantService` so `adminUserId`, `timezone`, and `currency` participate in request hashing and one local JDBC transaction persists the platform-scoped idempotency record, `CREATING` Tenant, `tenant.provisioning.requested.v1` Outbox, and `TENANT_CREATE_ACCEPTED` replay payload.
- **IAM membership & `TENANT_ADMIN` provisioning (Task 4, `bd6af7a`..`a9cbccd`)**: Implemented IAM's transactional Inbox consumer verifying an existing `ACTIVE` `platform_user`, idempotently binding `tenant_user_membership`, `TENANT_ADMIN` role with **exact** three approved permissions (`tenant:user:manage`, `tenant:role:manage`, `organization:team:manage`), `user_role`, and publishing `iam.tenant.provisioning.completed.v1` or `iam.tenant.provisioning.failed.v1` (+ `integration_task` on deterministic rejection).
- **Tenant completion & baseline initialization (Task 5, `b978e17`)**: Implemented `TenantProvisioningPolicy`, `TenantProvisioningEventParser`, `JdbcTenantProvisioningRepository`, `TenantProvisioningCompletionService`, `TenantProvisioningConsumer`, `TenantProvisioningProperties`, and `TenantProvisioningConfiguration` to lock `CREATING` Tenants, verify `tenantCreateRequestId`, initialize `tenant_quota` (DDL defaults), declared `tenant_feature` rows, and explicit `tenant_route`, transition `CREATING -> ACTIVE` (`version` 0 -> 1), and enqueue `tenant.tenant.created.v1` atomically inside the Inbox transaction.
- **Tenant v2 REST 202 boundary & API metadata (Task 6, `f283dc0`)**: Exposed `POST /api/platform/v2/tenants` returning `202 Accepted` (`CREATING`, `version: 0`) behind validation-before-authorization and fail-closed HTTPS/mTLS `PlatformAuthorizationPort` (`IamPlatformAuthorizationClient`), added `tenant/V2__tenant_create_request_id.sql`, `04-openapi/tenant-v2.yaml`, and updated `error-codes.yaml`, `API-CATALOG.yaml`, and `TRACEABILITY-MATRIX.csv`.
- **Cross-service MySQL + RabbitMQ Docker verification (Task 7, `c328770`)**: Added `IntegrationTenantProvisioningIT` and `scripts/verify_rabbit_mysql_docker.py` executing real MySQL 8.4 (separate Tenant and IAM schemas) and RabbitMQ 3.13 broker tests with guaranteed container cleanup.
- **Post-review hardening (Task 8 fix pass, `7e5a6d9`)**: Extracted tracked `TenantCreateErrors` (removing any edit to untracked `CommonErrors.java`), tightened Bearer token ASCII/length validation and status-first HTTP response handling, added raw duplicate-key JSON rejection prior to Inbox, made baseline initialization idempotent with Savepoint rollback on conflicting pre-existing routes, shielded post-validation runtime exceptions in `TenantCreateV2Controller` (+ `MockMvc` coverage), and added real RabbitMQ requeue/recovery IT coverage for Tenant outbox failures.

## API Semantics

- **Endpoint**: `POST /api/platform/v2/tenants` (`operationId: postTenantsV2`, `spec/alop-v7.0/04-openapi/tenant-v2.yaml`)
- **Success**: `202 Accepted` returning `{ "tenantId", "tenantCreateRequestId", "status": "CREATING", "version": 0 }`. Replaying the same `Idempotency-Key` with an identical request returns the identical `202` payload without creating duplicate Tenants, Outbox rows, IAM grants, or `TenantCreated` events.
- **Error mapping**:
  - `400 TENANT_INVALID_REQUEST`: malformed JSON or invalid request/header/locale values (rejected before calling IAM or opening DB transactions).
  - `403 TENANT_ACCESS_DENIED`: missing/malformed Bearer token or IAM platform authorization denial (`platform:tenant:create`).
  - `404 TENANT_PACKAGE_NOT_FOUND`: package code missing or not `ACTIVE`.
  - `409 IDEMPOTENCY_KEY_CONFLICT`: same `Idempotency-Key` reused with different payload (including `adminUserId`, `timezone`, `currency`, or `packageCode`).
  - `409 TENANT_CREATE_REQUEST_CONFLICT`: duplicate `tenantCode` or `tenantCreateRequestId`.
  - `503 TENANT_CREATE_NOT_READY` (`retryable: true`): IAM transport/5xx failure or local DB/runtime failure before commit (no internal SQL/exception details leaked).
- **Status observation**: Tenant transitions asynchronously to `ACTIVE` only after IAM completion and Tenant baseline initialization commit together; status is observed through Tenant query capabilities rather than fabricating an unimplemented status endpoint.

## Migration Order & Frozen Boundaries

Applied in strict dependency order by `scripts/verify_rabbit_mysql_docker.py`:

1. `alop_schema_it`: `iam/V1__init.sql` -> `tenant/V1__init.sql` -> `tenant/V2__tenant_create_request_id.sql` -> `integration/V1__init.sql`
2. `alop_tenant_it` (Tenant service schema): `tenant/V1__init.sql` -> `tenant/V2__tenant_create_request_id.sql` -> `integration/V1__init.sql`
3. `alop_iam_it` (IAM service schema): `iam/V1__init.sql` -> `integration/V1__init.sql`

Frozen files verified unchanged byte-for-byte:
- `spec/alop-v7.0/03-database/flyway/iam/V1__init.sql`
- `spec/alop-v7.0/03-database/flyway/tenant/V1__init.sql`
- `spec/alop-v7.0/03-database/flyway/integration/V1__init.sql`
- `spec/alop-v7.0/04-openapi/tenant.yaml`

## Verification Evidence

All commands executed against commit `7e5a6d9` (zero failures, zero errors, zero skipped tests):

| Suite / Gate | Command | Result |
| --- | --- | --- |
| Framework `alop-common` | `mvn -f backend/pom.xml -pl alop-iam/alop-iam-server,alop-tenant/alop-tenant-server -am test -B` | **4 / 4 PASS** |
| Framework `alop-spring-boot-starter-inbox` | (same reactor) | **13 / 13 PASS** |
| Framework `alop-spring-boot-starter-mq` | (same reactor) | **41 / 41 PASS** |
| Framework `alop-spring-boot-starter-outbox` | (same reactor) | **7 / 7 PASS** |
| IAM `alop-iam-server` | (same reactor) | **61 / 61 PASS** |
| Tenant `alop-tenant-server` | (same reactor) | **105 / 105 PASS** |
| Test support compile | `mvn -f backend/pom.xml -pl alop-framework/alop-test-support -am -DskipTests test-compile -B` | **BUILD SUCCESS** |
| Real MySQL 8.4 + RabbitMQ 3.13 Docker IT | `python scripts/verify_rabbit_mysql_docker.py` | **27 / 27 PASS** (`IntegrationIamTenantProvisioningIT` 7/7, `IntegrationTenantCreateIT` 14/14, `IntegrationTenantProvisioningIT` 6/6); zero leftover containers |
| Event schema & registry contracts | `python -m unittest scripts/test_tenant_provisioning_events.py` | **8 / 8 PASS** |
| Project POM & spec YAML/CSV/JSON checks | `python scripts/validate_project.py` + YAML/CSV/JSON parse + `git diff --check` | **PASS** |

### Real Docker & Retry/Dead-Task Evidence (`IntegrationTenantProvisioningIT`)

- **E2E happy path**: `POST /api/platform/v2/tenants` (`202 CREATING`) -> `JdbcOutboxStore.claim`/`markPublished` -> RabbitMQ `alop.events` (`tenant.provisioning.requested.v1`) -> IAM `TenantProvisioningConsumer` (`tenant_user_membership`, `TENANT_ADMIN` role with exact 3 permissions, no `payment:execute`, `user_role`, `mq_inbox=PROCESSED`, `iam.tenant.provisioning.completed.v1`) -> RabbitMQ -> Tenant `TenantProvisioningConsumer` (`tenant_quota` DDL defaults, declared `tenant_feature` only, `tenant_route`, `CREATING -> ACTIVE` `version=1`, `tenant.tenant.created.v1` with `adminUserId=7` != platform actor `9999`, zero writes to `tenant_config`/`tenant_branding`/`support_session`).
- **Duplicate delivery**: Re-publishing both `tenant.provisioning.requested.v1` and `iam.tenant.provisioning.completed.v1` through RabbitMQ leaves counts unchanged (`version=1`, 1 membership, 1 quota, 1 `tenant.tenant.created.v1`).
- **Disabled admin user**: Keeps Tenant `CREATING` (`version=0`), writes zero baseline rows, and records `manual_required=1` `integration_task` (`TENANT_ADMIN_USER_UNAVAILABLE`) in both IAM and Tenant schemas.
- **Missing route policy**: Keeps Tenant `CREATING` (`version=0`), writes zero baseline rows, and records `manual_required=1` `integration_task` (`TENANT_PROVISIONING_ROUTE_UNAVAILABLE`).
- **Transient Tenant outbox failure & recovery**: MySQL trigger aborts `mq_outbox` insert -> full InnoDB rollback (`CREATING`, zero quota/feature/route/inbox) + RabbitMQ `basicNack(requeue=true)` -> trigger dropped -> redelivered message activates Tenant atomically.
- **Outbox retry & dead task**: `scheduleRetry` sets `RETRY`/`retry_count=1`; `markDead` failure rollback verified via MySQL trigger (no orphan `DEAD` row); successful `markDead` atomically commits `DEAD` + `OUTBOX_DELIVERY` `integration_task` (`manual_required=1`, `RABBIT_PUBLISH_EXHAUSTED`).
- **Poison message quarantine**: Malformed message rejected with `basicNack(requeue=false)` routes to `alop-tenant.tenant-provisioning.quarantine` with zero `mq_inbox` rows.

## Explicit Non-Goals & Remaining Project Truth

- **Not production-ready as a whole**: This task closes the Tenant v2 provisioning Saga slice only. Other business domains (Asset, Reservation, CRM, Agreement, Billing, Payment, Finance, Invoice, AP, Owner Settlement, Notification, Search, React Admin, UniApp) remain skeletons or unimplemented.
- **Out-of-scope items preserved**: No new platform user registration/invitations, no extra business permissions granted to `TENANT_ADMIN`, no `support_session` / `tenant_branding` / generic `tenant_config` writes during CreateTenant, no cross-service compensation deletion, and IAM-side `/internal/iam/v1/platform/authorize` endpoint remains under TASK-003.
- **Pre-existing dirty workspace baseline**: Per the plan workspace rule, unrelated pre-existing untracked baseline files in this checkout (`alop-common` error/id/tenant classes, `RabbitEventEnvelope`, `OutboxEvent`, `TenantRepository`, etc., and pre-existing POM modifications) were intentionally left unstaged and must be reconciled separately before cutting a clean release branch.
