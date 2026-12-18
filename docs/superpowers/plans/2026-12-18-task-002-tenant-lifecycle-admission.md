# TASK-002 Tenant Lifecycle & Gateway Admission Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Deliver `alop-tenant`'s frozen V1 platform lifecycle REST commands (`suspend`, `resume`, `terminate`) using zero-`SELECT FOR UPDATE` two-phase optimistic CAS + transactional Outbox events, plus `alop-tenant`'s internal mTLS admission endpoint and `alop-gateway`'s parallel live Tenant `ACTIVE` admission enforcement.

**Architecture:** `alop-tenant-server` handles lifecycle mutations in two phases: a lock-free snapshot `SELECT` and out-of-transaction domain/readiness check followed by a short JDBC write transaction executing `UPDATE tenant SET status=?, version=version+1, updated_by=?, updated_at=UTC_TIMESTAMP(3) WHERE id=? AND status=? AND version=?` and atomically enqueuing a versioned Outbox event. `alop-tenant-server` exposes a read-only mTLS admission endpoint (`POST /internal/tenant/v1/admission/verify`), which `alop-gateway` invokes in parallel with IAM membership verification (`Mono.zip`) using bounded concurrency, a 500ms timeout, zero retries, zero positive caching, and strict IAM-before-Tenant error precedence.

**Tech Stack:** Java 21, Spring Boot 3.5, Spring Web MVC, Spring WebFlux/WebClient, Spring Cloud Gateway, Spring Boot SSL Bundles, JDBC/MySQL 8.4, RabbitMQ 3.13, Maven, JUnit 5, Python 3.11.

**Spec:** `docs/superpowers/specs/2026-12-18-task-002-tenant-lifecycle-admission-design.md`

## Global Constraints

- **Zero `SELECT ... FOR UPDATE`**: No production SQL, repository method, or query in this slice may use `FOR UPDATE` or `LOCK IN SHARE MODE`.
- **Frozen V1 & Baseline Preservation**: Never modify `spec/alop-v7.0/03-database/flyway/{iam,tenant,integration}/V1__init.sql`, `spec/alop-v7.0/04-openapi/{iam,tenant}.yaml`, `spec/alop-v7.0/10-registries/permissions.yaml`, or any pre-existing dirty/untracked baseline file (`CommonErrors.java`, `TenantRepository.java`, `TenantStatus.java`, `TenantTerminationReadiness.java`, `alop-test-support/pom.xml`, etc.).
- **Zero Cross-DB Reads & Zero Secrets**: `alop-iam` and `alop-gateway` never read `tenant`; `alop-tenant` never reads IAM tables; zero hardcoded certificates, keys, or tokens in code, tests, or responses.
- **Fail-Closed & Zero Positive Caching**: Gateway admission enforces strict `https://`, `Redirect.NEVER`, explicit `HTTPS` endpoint identification, `16KB` response cap, default `500ms` timeout (`1ms..5s`), default `128` max in-flight (`1..1024`), zero retries, zero positive caching, and `FailClosedTenantTerminationReadinessChecker` defaulting to `blocked()`.
- **No False Completion Claims**: Explicitly document this as a TASK-002 lifecycle & admission slice, not full TASK-002 or V7.0 production readiness.

## Review Focus

1. **Tenant-status oracle prevention on revoked/invalid membership**: When IAM rejects with `401`/`403` while Tenant simultaneously returns `403 TENANT_DISABLED`, Gateway must deterministically return IAM's `401`/`403` rather than leaking suspended tenant status (pinned in Task 4 `GatewayJwtTenantFilterTest`).
2. **Control characters, whitespace-only, or oversized `reason` and non-positive/unreadable path/body inputs on V1 REST**: `TenantLifecycleV1Controller` must return `400 TENANT_INVALID_REQUEST` with `ApiResponse` shape before calling IAM or opening a DB connection (pinned in Task 2 `TenantLifecycleV1ControllerTest`).
3. **Concurrent CAS race under MySQL `REPEATABLE READ`**: Two simultaneous `suspend` (or `suspend` vs `terminate`) commands reading the same `(status, version)` must result in exactly 1 committed update + 1 Outbox event and 1 `409 OPTIMISTIC_LOCK_CONFLICT` with zero extra Outbox rows (pinned in Task 5 `IntegrationTenantLifecycleAndAdmissionIT`).
4. **Duplicate or malformed `X-Selected-Tenant-Id` and unknown DB status enum on Tenant internal admission**: `TenantAdmissionController` must reject duplicate/non-positive `X-Selected-Tenant-Id` with `400 TENANT_INVALID_REQUEST`, map unknown DB status to `503 TENANT_UNAVAILABLE`, and never echo SQL/internal exceptions (pinned in Task 3 `TenantAdmissionControllerTest` & `JdbcTenantAdmissionRepositoryTest`).
5. **Gateway `TenantAdmissionClient` permit release & body integrity**: In-flight permits must release exactly once on completion, cancel (`dispose()`), timeout, non-200 (`400`/`403`/`404`/`503`), and sync throw; a malformed `200` (`acceptsBusinessTraffic=false`, `status!=ACTIVE`, or mismatched `tenantId`) must fail closed with `503 TENANT_UNAVAILABLE` (pinned in Task 4 `TenantAdmissionClientTest`).

---

### Task 1: Freeze additive contracts, IAM V3 permission migration, and lifecycle event schemas

**Files:**
- Modify: `spec/alop-v7.0/02-domain/tenant/DOMAIN-SPEC.md` (Section 9 optimistic CAS alignment)
- Create: `spec/alop-v7.0/03-database/flyway/iam/V3__platform_tenant_lifecycle_permissions.sql`
- Create: `spec/alop-v7.0/04-openapi/tenant-internal.yaml`
- Modify: `spec/alop-v7.0/11-codegen/API-CATALOG.yaml`
- Modify: `spec/alop-v7.0/11-codegen/TRACEABILITY-MATRIX.csv`
- Modify: `spec/alop-v7.0/10-registries/error-codes.yaml`
- Create: `spec/alop-v7.0/05-events/schemas/tenant-suspended-v1.schema.json`
- Create: `spec/alop-v7.0/05-events/schemas/tenant-resumed-v1.schema.json`
- Create: `spec/alop-v7.0/05-events/schemas/tenant-terminating-v1.schema.json`
- Create: `spec/alop-v7.0/05-events/schemas/tenant-terminated-v1.schema.json`
- Modify: `spec/alop-v7.0/05-events/event-registry.yaml`
- Modify: `spec/alop-v7.0/05-events/registry.md`
- Modify: `spec/alop-v7.0/11-codegen/EVENT-PRODUCER-CONSUMER-MATRIX.yaml` (via `scripts/generate_event_matrix.py`)
- Test: `scripts/test_tenant_provisioning_events.py`

**Interfaces:**
- Produces:
  - IAM V3 permission catalog entry `platform:tenant:suspend` (`id=700000000002`, bound to `PLATFORM_TENANT_OPERATOR` `id=700000000001`, zero `platform_user_role` rows).
  - Internal endpoint contract `POST /internal/tenant/v1/admission/verify` (`verifyTenantAdmissionForGateway`, `X-Selected-Tenant-Id`, `TenantAdmissionResponse`, `TenantAdmissionError`).
  - Stable error codes `TENANT_NOT_FOUND` (404, non-retryable) and `TENANT_UNAVAILABLE` (503, retryable).
  - Four lifecycle Outbox event contracts: `tenant.tenant.suspended.v1`, `tenant.tenant.resumed.v1`, `tenant.tenant.terminating.v1`, `tenant.tenant.terminated.v1`.

- [ ] **Step 1: Extend `scripts/test_tenant_provisioning_events.py` with failing tests for the 4 lifecycle event contracts**

Add the 4 event types to `CONTRACTS` with required `data` fields (`tenantId`, `tenantCode`, `previousStatus`, `currentStatus`, `actorUserId`, `reason`), add `maxLength` validation support to `assert_contract`, and add negative tests for oversized `reason` (`> 512`), missing `actorUserId`, and unexpected extra `data` field.

- [ ] **Step 2: Run the contract test to confirm RED**

Run: `python -m unittest scripts/test_tenant_provisioning_events.py`
Expected: FAIL (`StopIteration` / missing event entries in `event-registry.yaml`).

- [ ] **Step 3: Create the additive contracts, IAM V3 migration, schemas, and update registries**

1. Update `spec/alop-v7.0/02-domain/tenant/DOMAIN-SPEC.md` Section 9 to document `optimistic CAS (id + expected status + expected version) without SELECT FOR UPDATE for lifecycle transitions`.
2. Create `spec/alop-v7.0/03-database/flyway/iam/V3__platform_tenant_lifecycle_permissions.sql` inserting `platform:tenant:suspend` (`700000000002`) into `platform_permission` and `(700000000001, 700000000002)` into `platform_role_permission` (zero rows in `platform_user_role`).
3. Create `spec/alop-v7.0/04-openapi/tenant-internal.yaml` for `POST /internal/tenant/v1/admission/verify` (`gatewayMtls`, `X-Selected-Tenant-Id`, responses `200`/`400`/`403`/`404`/`503` with `TenantAdmissionResponse` and `TenantAdmissionError` schemas).
4. Append `verifyTenantAdmissionForGateway` to `API-CATALOG.yaml`, append `TENANT-LIFECYCLE-ADMISSION-001` to `TRACEABILITY-MATRIX.csv`, and add `TENANT_NOT_FOUND` (404) & `TENANT_UNAVAILABLE` (503) under `tenant:` in `error-codes.yaml`.
5. Create the 4 lifecycle JSON Schema files matching `tenant-created-v1.schema.json` envelope rules + `data` (`tenantId`, `tenantCode`, `previousStatus`, `currentStatus`, `actorUserId`, `reason` `1..512`, `additionalProperties: false`), register all 4 in `event-registry.yaml` and `registry.md`, and run `python scripts/generate_event_matrix.py` to regenerate `EVENT-PRODUCER-CONSUMER-MATRIX.yaml`.

- [ ] **Step 4: Verify GREEN & frozen boundaries**

Run:
- `python -m unittest scripts/test_tenant_provisioning_events.py`
- `python scripts/validate_project.py`
- YAML/CSV parse check for `tenant-internal.yaml`, `API-CATALOG.yaml`, `error-codes.yaml`, `TRACEABILITY-MATRIX.csv`
- `git diff --quiet -- spec/alop-v7.0/03-database/flyway/iam/V1__init.sql spec/alop-v7.0/03-database/flyway/tenant/V1__init.sql spec/alop-v7.0/03-database/flyway/integration/V1__init.sql spec/alop-v7.0/04-openapi/iam.yaml spec/alop-v7.0/04-openapi/tenant.yaml spec/alop-v7.0/10-registries/permissions.yaml`
Expected: All pass with exit code 0.

- [ ] **Step 5: Commit Task 1**

Stage only the Task 1 contract/migration/schema/test files, check `git diff --cached --check`, and commit `docs: freeze tenant lifecycle events, IAM V3 permission, and internal admission contract`.

---

### Task 2: Implement `alop-tenant` zero-`FOR UPDATE` lifecycle service, Outbox events, and frozen V1 REST controller

**Files:**
- Create: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/application/error/TenantLifecycleErrors.java`
- Create: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/application/port/TenantLifecycleRepository.java`
- Create: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/application/port/TenantTerminationReadinessPort.java`
- Create: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/application/port/TenantLifecycleEventPublisher.java`
- Create: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/application/service/TenantLifecycleResult.java`
- Create: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/application/service/TenantLifecycleService.java`
- Create: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/infrastructure/persistence/repository/JdbcTenantLifecycleRepository.java`
- Create: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/infrastructure/security/FailClosedTenantTerminationReadinessChecker.java`
- Create: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/infrastructure/messaging/JdbcTenantLifecycleEventPublisher.java`
- Create: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/interfaces/rest/ReasonRequest.java`
- Create: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/interfaces/rest/TenantLifecycleApiResponse.java`
- Create: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/interfaces/rest/TenantLifecycleV1Controller.java`
- Create: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/infrastructure/config/TenantLifecycleConfiguration.java`
- Test: `backend/alop-tenant/alop-tenant-server/src/test/java/com/company/alop/tenant/application/service/TenantLifecycleServiceTest.java`
- Test: `backend/alop-tenant/alop-tenant-server/src/test/java/com/company/alop/tenant/interfaces/rest/TenantLifecycleV1ControllerTest.java`

**Interfaces:**
- Consumes: `Tenant`, `TenantStatus`, `TenantTerminationReadiness`, `PlatformAuthorizationPort`, `JdbcOutboxStore`, `InternalEventContext.Provider`, `TenantCreateErrors`, `CommonErrors`.
- Produces:
  - `TenantLifecycleErrors.TENANT_NOT_FOUND` (404) & `TENANT_UNAVAILABLE` (503).
  - `TenantLifecycleRepository`: `Optional<Tenant> findById(Connection, long)` (no `FOR UPDATE`), `void compareAndUpdateLifecycle(Connection, Tenant, TenantStatus, long, long)`.
  - `TenantTerminationReadinessPort`: `TenantTerminationReadiness check(long tenantId)` (default fail-closed `blocked()`).
  - `TenantLifecycleService`: `suspend`, `resume`, `requestTermination`, `finalizeTermination` `(long tenantId, long actorUserId, String reason, String traceId) -> TenantLifecycleResult(long tenantId, TenantStatus status, long version)`.
  - `TenantLifecycleV1Controller`: `POST /api/platform/v1/tenants/{tenantId}/{suspend,resume,terminate}` requiring `platform:tenant:suspend`.

- [ ] **Step 1: Write failing unit tests for `TenantLifecycleServiceTest` and `TenantLifecycleV1ControllerTest`**

Cover in `TenantLifecycleServiceTest` (using real JDBC H2 MySQL-mode `DataSource` + `JdbcTenantLifecycleRepository` + `JdbcTenantLifecycleEventPublisher` + `JdbcOutboxStore`):
- Happy path: `suspend` (`ACTIVE->SUSPENDED`, `updated_by` persisted, `tenant.tenant.suspended.v1` outbox written), `resume` (`SUSPENDED->ACTIVE`, `tenant.tenant.resumed.v1`), `requestTermination` (`ACTIVE|SUSPENDED|EXPIRED->TERMINATING`, `tenant.tenant.terminating.v1`), `finalizeTermination` with ready checker (`TERMINATING->TERMINATED`, `tenant.tenant.terminated.v1`).
- Fail-closed readiness: default `FailClosedTenantTerminationReadinessChecker` rejects `finalizeTermination` with `TENANT_TERMINATION_BLOCKED` and leaves status `TERMINATING` with 0 outbox rows; also verify readiness checker runs outside any active DB transaction (`autoCommit` not held).
- Invalid transitions (`CREATING->suspend`, `ACTIVE->resume`, `TERMINATED->suspend/resume/terminate`) throw `TENANT_INVALID_STATE` with 0 writes; missing tenant throws `TENANT_NOT_FOUND`.
- Optimistic CAS conflict: mutating `version` or `status` between Phase 1 read and Phase 2 write causes `compareAndUpdateLifecycle` to throw `OPTIMISTIC_LOCK_CONFLICT` with full rollback and 0 new Outbox rows; Outbox failure rolls back the `tenant` row update atomically.
- Static guard test: assert `JdbcTenantLifecycleRepository` SQL contains zero `FOR UPDATE` or `LOCK IN SHARE MODE`.

Cover in `TenantLifecycleV1ControllerTest` (direct calls + `MockMvc`):
- `POST /api/platform/v1/tenants/{tenantId}/{suspend,resume,terminate}` return `200 OK` with `ApiResponse { code: "OK", message: "success", traceId, data: { tenantId, status, version } }`.
- Invalid `tenantId` (`<= 0`), null body, malformed JSON (`HttpMessageNotReadableException`), blank/whitespace-only/control-char/`> 512` `reason` return `400 TENANT_INVALID_REQUEST` (`ApiResponse` with `traceId`) without calling IAM or service.
- Missing/unauthorized Bearer token (`TENANT_ACCESS_DENIED`) returns `403 TENANT_ACCESS_DENIED` without calling service; IAM outage (`TENANT_CREATE_NOT_READY` or runtime exception) and `SQLException` return `503 TENANT_UNAVAILABLE` without echoing token or SQL.
- Domain conflicts (`TENANT_NOT_FOUND` -> 404, `TENANT_INVALID_STATE` / `OPTIMISTIC_LOCK_CONFLICT` -> 409) map accurately.

- [ ] **Step 2: Run focused tests to confirm RED**

Run: `mvn -f backend/pom.xml -pl alop-tenant/alop-tenant-server -am "-Dtest=TenantLifecycleServiceTest,TenantLifecycleV1ControllerTest" "-Dsurefire.failIfNoSpecifiedTests=false" test -B`
Expected: Compilation failure because lifecycle classes do not exist yet.

- [ ] **Step 3: Implement the zero-`FOR UPDATE` lifecycle repository, Outbox publisher, service, controller, and Spring config**

- `JdbcTenantLifecycleRepository`: plain `SELECT` in `findById` (zero `FOR UPDATE`) and `UPDATE tenant SET status=?, version=version+1, updated_by=?, updated_at=UTC_TIMESTAMP(3) WHERE id=? AND status=? AND version=?` in `compareAndUpdateLifecycle` throwing `OPTIMISTIC_LOCK_CONFLICT` when affected rows != 1.
- `TenantLifecycleService`: Phase 1 plain snapshot read (`autoCommit=true` connection, closed before Phase 2) + domain transition + out-of-tx `readinessPort.check` -> Phase 2 short local write tx (`autoCommit=false`: CAS update -> Outbox enqueue -> `commit`, full `rollback` on any failure).
- `TenantLifecycleV1Controller`: frozen `tenant.yaml` paths, `platform:tenant:suspend` permission via `PlatformAuthorizationPort`, `ApiResponse` envelope with `traceId`.
- `TenantLifecycleConfiguration`: wire repository, event publisher, `FailClosedTenantTerminationReadinessChecker`, service, and controller cleanly alongside `TenantCreateConfiguration`.

- [ ] **Step 4: Run `alop-tenant-server` full test suite to confirm GREEN**

Run: `mvn -f backend/pom.xml -pl alop-tenant/alop-tenant-server -am test -B`
Expected: BUILD SUCCESS, all existing + new `alop-tenant-server` tests pass.

- [ ] **Step 5: Commit Task 2**

Stage only Task 2 files, run `git diff --cached --check`, commit `feat: implement optimistic-CAS tenant lifecycle commands and V1 REST endpoints`.

---

### Task 3: Implement `alop-tenant` internal mTLS tenant admission endpoint

**Files:**
- Create: `backend/alop-tenant/alop-tenant-api/src/main/java/com/company/alop/tenant/api/dto/TenantAdmissionResponse.java`
- Create: `backend/alop-tenant/alop-tenant-api/src/main/java/com/company/alop/tenant/api/dto/TenantAdmissionError.java`
- Create: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/application/port/TenantAdmissionRepository.java`
- Create: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/infrastructure/persistence/repository/JdbcTenantAdmissionRepository.java`
- Create: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/interfaces/internal/TenantAdmissionController.java`
- Modify: `backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/infrastructure/config/TenantLifecycleConfiguration.java`
- Modify: `backend/alop-tenant/alop-tenant-server/src/main/resources/application.yml`
- Test: `backend/alop-tenant/alop-tenant-server/src/test/java/com/company/alop/tenant/infrastructure/persistence/repository/JdbcTenantAdmissionRepositoryTest.java`
- Test: `backend/alop-tenant/alop-tenant-server/src/test/java/com/company/alop/tenant/interfaces/internal/TenantAdmissionControllerTest.java`

**Interfaces:**
- Produces:
  - `alop-tenant-api`: `TenantAdmissionResponse` (`userId`-free POJO with `tenantId`, `status`, `acceptsBusinessTraffic`), `TenantAdmissionError` (`code`).
  - `TenantAdmissionController`: `POST /internal/tenant/v1/admission/verify` (`produces = application/json`), reading single positive `X-Selected-Tenant-Id` header via `HttpHeaders`, returning `200`/`400`/`403`/`404`/`503`.
  - `alop-tenant-server/application.yml`: `server.ssl.client-auth: need` and `server.ssl.bundle: ${ALOP_TENANT_SERVER_SSL_BUNDLE:tenant-server}`.

- [ ] **Step 1: Write failing tests for `JdbcTenantAdmissionRepositoryTest` and `TenantAdmissionControllerTest`**

Cover:
- `JdbcTenantAdmissionRepositoryTest`: plain `SELECT status FROM tenant WHERE id = ?` (assert SQL contains no `FOR UPDATE`), returns `Optional.of(ACTIVE|SUSPENDED|...)`, `Optional.empty()` for unknown ID, and throws `SQLException` on unknown DB status value.
- `TenantAdmissionControllerTest` (direct + `MockMvc`):
  - `ACTIVE` -> `200 { tenantId, status: "ACTIVE", acceptsBusinessTraffic: true }` (exact 3 JSON fields).
  - `CREATING`, `SUSPENDED`, `EXPIRED`, `TERMINATING`, `TERMINATED` -> `403 { code: "TENANT_DISABLED" }`.
  - Missing tenant -> `404 { code: "TENANT_NOT_FOUND" }`.
  - Missing, blank, zero, negative, non-numeric, leading-zero, overflow, or duplicate `X-Selected-Tenant-Id` -> `400 { code: "TENANT_INVALID_REQUEST" }` without calling repository.
  - `SQLException` or unexpected `RuntimeException` -> `503 { code: "TENANT_UNAVAILABLE" }` without leaking SQL or message.
  - `application.yml` test verifying `client-auth: need` and `bundle: ${ALOP_TENANT_SERVER_SSL_BUNDLE:tenant-server}` with zero hardcoded secrets.

- [ ] **Step 2: Run focused tests to confirm RED**

Run: `mvn -f backend/pom.xml -pl alop-tenant/alop-tenant-server -am "-Dtest=JdbcTenantAdmissionRepositoryTest,TenantAdmissionControllerTest" "-Dsurefire.failIfNoSpecifiedTests=false" test -B`
Expected: Compilation failure.

- [ ] **Step 3: Implement DTOs, read-only repository, internal controller, wiring, and `application.yml` mTLS config**

Implement exact status/error contract with zero `FOR UPDATE` and zero positive cache.

- [ ] **Step 4: Run `alop-tenant-server` full test suite to confirm GREEN**

Run: `mvn -f backend/pom.xml -pl alop-tenant/alop-tenant-server -am test -B`
Expected: BUILD SUCCESS.

- [ ] **Step 5: Commit Task 3**

Stage only Task 3 files, run `git diff --cached --check`, commit `feat: expose tenant internal mTLS admission endpoint`.

---

### Task 4: Implement `alop-gateway` parallel mTLS Tenant admission and real mTLS handshake test

**Files:**
- Modify: `backend/alop-gateway/pom.xml` (add `alop-tenant-api`)
- Create: `backend/alop-gateway/src/main/java/com/company/alop/gateway/security/GatewayTenantAdmissionAuthority.java`
- Create: `backend/alop-gateway/src/main/java/com/company/alop/gateway/security/GatewayTenantUnavailableException.java`
- Create: `backend/alop-gateway/src/main/java/com/company/alop/gateway/security/TenantAdmissionClientProperties.java`
- Create: `backend/alop-gateway/src/main/java/com/company/alop/gateway/security/TenantAdmissionClient.java`
- Modify: `backend/alop-gateway/src/main/java/com/company/alop/gateway/security/GatewayJwtTenantFilter.java`
- Modify: `backend/alop-gateway/src/main/java/com/company/alop/gateway/security/GatewayTenantSecurityConfiguration.java`
- Modify: `backend/alop-gateway/src/main/resources/application.yml`
- Create: `backend/alop-gateway/src/test/java/com/company/alop/gateway/security/TenantAdmissionClientTest.java`
- Create: `backend/alop-gateway/src/test/java/com/company/alop/gateway/security/GatewayTenantMtlsHandshakeTest.java`
- Modify: `backend/alop-gateway/src/test/java/com/company/alop/gateway/security/GatewayJwtTenantFilterTest.java`
- Modify: `backend/alop-gateway/src/test/java/com/company/alop/gateway/security/GatewayStartupSecurityTest.java`

**Interfaces:**
- Consumes: `alop-tenant-api` (`TenantAdmissionResponse`, `TenantAdmissionError`), `GatewayAuthRoutePolicy`, `GatewayMembershipAuthority`, `CommonErrors.TENANT_DISABLED`.
- Produces:
  - `GatewayTenantAdmissionAuthority`: `Mono<Void> verifyActive(long selectedTenantId)`.
  - `TenantAdmissionClientProperties` (`alop.security.tenant.{base-url,ssl-bundle,verify-timeout,max-in-flight,bypass-paths}`).
  - `@Bean("tenantAdmissionWebClient") @Qualifier("tenantAdmissionWebClient") WebClient tenantAdmissionWebClient(...)`.
  - Updated `GatewayJwtTenantFilter` accepting `GatewayTenantAdmissionAuthority` and `GatewayAuthRoutePolicy tenantBypassPolicy`, running IAM + Tenant verification in parallel (`Mono.zip`) with deterministic IAM-first error precedence.

- [ ] **Step 1: Write failing unit and real mTLS tests in `alop-gateway`**

Cover:
- `TenantAdmissionClientTest`:
  - Active 200 admits and sends `POST /internal/tenant/v1/admission/verify` + `X-Selected-Tenant-Id: 100` with **no `Authorization` header** and no retry.
  - `403` and `404` -> `BusinessException(CommonErrors.TENANT_DISABLED)` (single attempt).
  - `400`/`5xx`/timeout/transport/malformed `200` (`acceptsBusinessTraffic=false`, `status="SUSPENDED"`, mismatched `tenantId`, empty body) -> `GatewayTenantUnavailableException` (single attempt).
  - Max in-flight CAS cap (`1`): rejects saturated call immediately without HTTP; releases permit exactly once on happy completion, cancel (`dispose()`), timeout, `403`/`404`/`503`, and sync throw.
- `GatewayJwtTenantFilterTest`:
  - Both IAM and Tenant active -> admits and attaches `TenantContext` attribute only.
  - IAM active + Tenant `TENANT_DISABLED` -> `403 {"code":"TENANT_DISABLED"}`; Tenant unavailable -> `503 {"code":"TENANT_UNAVAILABLE"}`.
  - **Security precedence (anti-oracle)**: IAM `401` + Tenant `403 TENANT_DISABLED` -> `401 TENANT_CONTEXT_REQUIRED`; IAM `403 TENANT_ACCESS_DENIED` + Tenant `403 TENANT_DISABLED` -> `403 TENANT_ACCESS_DENIED`; IAM `503` + Tenant `403` -> `503 IAM_UNAVAILABLE`.
  - **Parallel execution**: verify both IAM and Tenant are invoked concurrently (`Mono.zip`).
  - **Exact `bypass-paths`**: configured callback/settlement path skips Tenant admission (0 Tenant calls) while STILL enforcing JWT + IAM membership (1 IAM call) and header scrubbing; non-matching/bypass-vector path (`%`, `..`, trailing `/`) still enforces Tenant admission.
  - Invalid JWT / tenant claim mismatch fails locally with 0 IAM calls AND 0 Tenant calls.
- `GatewayStartupSecurityTest`:
  - Missing `alop.security.tenant.base-url` or `alop.security.tenant.ssl-bundle`, plaintext `http://` tenant URL, unregistered tenant SSL bundle, wildcard/relative `bypass-paths` fail startup with property-specific root causes.
  - Valid IAM + Tenant HTTPS/SSL-bundle config wires all beans cleanly even alongside an unrelated `otherWebClient` bean (3 `WebClient` beans coexist via qualifiers!).
- `GatewayTenantMtlsHandshakeTest`:
  - Ephemeral JDK `keytool` CA + `localhost` server cert + `CN=alop-gateway` client cert against `HttpsServer` with `setNeedClientAuth(true)`:
    - Positive: trusted `gateway-tenant-mtls` bundle succeeds, server observes `POST /internal/tenant/v1/admission/verify`, `X-Selected-Tenant-Id: 100`, `Authorization == null`, and `CN=alop-gateway`.
    - Negative: `no-client-cert` bundle fails TLS handshake -> fail-closed `GatewayTenantUnavailableException` (503).

- [ ] **Step 2: Run focused Gateway tests to confirm RED**

Run: `mvn -f backend/pom.xml -pl alop-gateway -am test -B`
Expected: Compilation failure.

- [ ] **Step 3: Implement Gateway Tenant admission SPI, properties, client, parallel filter orchestration, and config**

Update `GatewayJwtTenantFilter` with clean parallel `Mono.zip` + deterministic IAM-first outcome resolution, `GatewayTenantSecurityConfiguration` with `@Qualifier("tenantAdmissionWebClient")`, and `alop-gateway/src/main/resources/application.yml` with `alop.security.tenant.*` placeholders (zero secrets).

- [ ] **Step 4: Run `alop-gateway` full test suite to confirm GREEN**

Run: `mvn -f backend/pom.xml -pl alop-gateway -am test -B`
Expected: BUILD SUCCESS, all Gateway unit + both mTLS handshake tests pass; zero cert files remain in repo.

- [ ] **Step 5: Commit Task 4**

Stage only Task 4 `alop-gateway` files, run `git diff --cached --check`, commit `feat: enforce parallel mTLS tenant admission in gateway filter`.

---

### Task 5: Verify end-to-end over real MySQL 8.4 + RS256, run fresh review, write handoff docs, and execute final gates

**Files:**
- Create: `backend/alop-framework/alop-test-support/src/test/java/com/company/alop/framework/test/support/IntegrationTenantLifecycleAndAdmissionIT.java`
- Modify: `scripts/verify_rabbit_mysql_docker.py` (add `iam/V3__platform_tenant_lifecycle_permissions.sql` + `IntegrationTenantLifecycleAndAdmissionIT`)
- Create: `backend/alop-tenant/alop-tenant-server/README.md`
- Modify: `backend/alop-gateway/README.md`
- Create: `docs/development/implementation/TASK-002-TENANT-LIFECYCLE-ADMISSION.md`
- Modify: `docs/project-management/PROGRESS.md` (append dated section only)

- [ ] **Step 1: Write `IntegrationTenantLifecycleAndAdmissionIT` and wire `iam/V3` into `verify_rabbit_mysql_docker.py`**

Verify against real MySQL 8.4 (`alop_schema_it`) + real 2048-bit RS256 RSA JWTs + live loopback HTTP:
1. `iam/V3` seeds `platform:tenant:suspend` attached to `PLATFORM_TENANT_OPERATOR` with zero rows in `platform_user_role`.
2. Full lifecycle & immediate admission loop: `ACTIVE` tenant -> `POST /internal/tenant/v1/admission/verify` returns `200`; authorized platform operator calls `POST /api/platform/v1/tenants/{id}/suspend` -> `200`, `updated_by` persisted, `tenant.tenant.suspended.v1` Outbox row written, admission immediately returns `403 TENANT_DISABLED`; operator calls `/resume` -> `200`, `tenant.tenant.resumed.v1` written, admission immediately returns `200`; operator calls `/terminate` -> `200` with status `TERMINATING`, `tenant.tenant.terminating.v1` written, admission immediately returns `403 TENANT_DISABLED`; default `finalizeTermination` fails with `409 TENANT_TERMINATION_BLOCKED` and tenant stays `TERMINATING`.
3. **True concurrent optimistic-CAS test (2 threads + `CountDownLatch`)**: two concurrent `suspend` (and `suspend` vs `terminate`) calls on the same `ACTIVE` tenant -> exactly 1 succeeds (`200`), 1 fails (`409 OPTIMISTIC_LOCK_CONFLICT` or `TENANT_INVALID_STATE`), DB `version` increments by exactly 1, and exactly 1 Outbox event row is created.
4. Tenant A/B isolation: suspending Tenant A immediately blocks Tenant A (`403 TENANT_DISABLED`) while Tenant B remains `200 ACTIVE`.
5. Unauthorized / tenant-only user denied `403 TENANT_ACCESS_DENIED` with zero DB or Outbox mutations; missing tenant returns `404 TENANT_NOT_FOUND`.

- [ ] **Step 2: Run `python scripts/verify_rabbit_mysql_docker.py` (with Docker Desktop started in same session)**

Expected: All 6 IT classes pass with 0 failures/errors/skips and zero leftover Docker containers. Commit `test: verify optimistic-CAS tenant lifecycle and admission over mysql`.

- [ ] **Step 3: Run fresh read-only code review & single TDD fix pass**

Dispatch a fresh read-only `research` subagent across all Workstream A commits; fix every Critical & Important finding in one RED->GREEN pass, record rulings and defer Minors.

- [ ] **Step 4: Write handoff documentation & run all fresh final verification gates**

Update/create `backend/alop-tenant/alop-tenant-server/README.md`, `backend/alop-gateway/README.md`, `docs/development/implementation/TASK-002-TENANT-LIFECYCLE-ADMISSION.md`, and append to `docs/project-management/PROGRESS.md`. Commit docs.
Run fresh verification gates:
- `mvn -f backend/pom.xml -pl alop-gateway,alop-iam/alop-iam-server,alop-tenant/alop-tenant-server -am test -B`
- `python scripts/verify_rabbit_mysql_docker.py`
- `python scripts/validate_project.py`
- `python -m unittest scripts/test_tenant_provisioning_events.py`
- `python -m py_compile scripts/verify_rabbit_mysql_docker.py` (delete `scripts/__pycache__`)
- `git diff --check` + frozen V1 & `permissions.yaml` unchanged check + zero `FOR UPDATE` grep check on newly added files.
