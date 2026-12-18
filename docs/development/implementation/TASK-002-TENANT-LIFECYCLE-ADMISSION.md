# TASK-002: Tenant Core Lifecycle (Optimistic CAS) & Gateway Live Admission Report

> **Scope Statement:** This report covers the **TASK-002 Tenant Core lifecycle & Gateway admission slice** (Workstream A in the A → B → C → D roadmap: frozen V1 `suspend`/`resume`/`terminate` endpoints using zero-`SELECT FOR UPDATE` two-phase optimistic CAS + Outbox events, internal mTLS tenant admission endpoint, and Gateway parallel mTLS live admission). It does **not** claim full `TASK-002` completion (package/quota/feature/config/route/branding/support-session management or automated expiration/readiness adapters) or ALOP Cloud V7.0 production readiness.

## Summary of Delivered Commits

Executed per `docs/superpowers/specs/2026-12-18-task-002-tenant-lifecycle-admission-design.md` and `docs/superpowers/plans/2026-12-18-task-002-tenant-lifecycle-admission.md`:

1. **Design & Plan Approval (`98c4c47`)**:
   - Approved lock-free two-phase optimistic CAS design (zero `SELECT ... FOR UPDATE`) and implementation plan after an independent Builder Check (`nothing important left`).
2. **Task 1 — Lifecycle Events, IAM V3 Permission & Internal Admission Contract (`b60c4eb`)**:
   - Aligned `spec/alop-v7.0/02-domain/tenant/DOMAIN-SPEC.md` Section 9 to optimistic CAS (`id + expected status + expected version`, zero `SELECT FOR UPDATE`).
   - Added additive migration `spec/alop-v7.0/03-database/flyway/iam/V3__platform_tenant_lifecycle_permissions.sql` seeding `platform:tenant:suspend` (`id=700000000002`) bound to `PLATFORM_TENANT_OPERATOR` (`id=700000000001`) with zero `platform_user_role` rows.
   - Added `spec/alop-v7.0/04-openapi/tenant-internal.yaml` (`POST /internal/tenant/v1/admission/verify`, `verifyTenantAdmissionForGateway`), registered in `API-CATALOG.yaml`, `TRACEABILITY-MATRIX.csv` (`TENANT-LIFECYCLE-ADMISSION-001`), and `error-codes.yaml` (`TENANT_NOT_FOUND` 404, `TENANT_UNAVAILABLE` 503).
   - Added 4 lifecycle Outbox JSON schemas (`tenant-{suspended,resumed,terminating,terminated}-v1.schema.json`), updated `event-registry.yaml` and `registry.md`, regenerated `EVENT-PRODUCER-CONSUMER-MATRIX.yaml` (51 events, 14 producers), and extended `scripts/test_tenant_provisioning_events.py` (9/9 PASS).
3. **Task 2 — Optimistic-CAS Lifecycle Service & Frozen V1 REST Endpoints (`7aeae49`)**:
   - Implemented `TenantLifecycleErrors`, `TenantLifecycleRepository`, `JdbcTenantLifecycleRepository` (zero `FOR UPDATE`, conditional CAS `UPDATE tenant SET status = ?, version = version + 1, updated_by = ?, updated_at = UTC_TIMESTAMP(3) WHERE id = ? AND status = ? AND version = ?`), `TenantTerminationReadinessPort`, `FailClosedTenantTerminationReadinessChecker`, `TenantLifecycleEventPublisher`, `JdbcTenantLifecycleEventPublisher`, `TenantLifecycleResult`, `TenantLifecycleService`, `ReasonRequest`, `TenantLifecycleApiResponse`, `TenantLifecycleV1Controller` (frozen V1 `/api/platform/v1/tenants/{tenantId}/{suspend,resume,terminate}`), and `TenantLifecycleConfiguration`.
4. **Task 3 — Internal mTLS Tenant Admission Endpoint (`91f11d7`)**:
   - Added `TenantAdmissionResponse` and `TenantAdmissionError` DTOs in `alop-tenant-api`.
   - Implemented lock-free `TenantAdmissionRepository` / `JdbcTenantAdmissionRepository` (`SELECT status FROM tenant WHERE id = ?`), `TenantAdmissionController` (`POST /internal/tenant/v1/admission/verify`), and `server.ssl.client-auth: need` + `bundle: ${ALOP_TENANT_SERVER_SSL_BUNDLE:tenant-server}` in `alop-tenant-server/src/main/resources/application.yml`.
5. **Task 4 — Gateway Parallel mTLS Tenant Admission & Real mTLS Handshake Test (`0cdd817`)**:
   - Added `GatewayTenantAdmissionAuthority`, `GatewayTenantUnavailableException`, `TenantAdmissionClientProperties`, and `TenantAdmissionClient` (strict `https://`, `Redirect.NEVER`, `HTTPS` endpoint identification, zero `Authorization` header forwarding, `16KB` cap, `500ms` default timeout, `128` default max in-flight, zero retries, zero positive cache, strict `200` body validation).
   - Updated `GatewayJwtTenantFilter` to invoke IAM membership verification and Tenant admission in parallel (`Mono.zip`) with deterministic IAM-first anti-oracle precedence and exact `bypass-paths` controls (`@Qualifier("tenantAdmissionWebClient")`, `@Qualifier("publicRoutePolicy")`, `@Qualifier("tenantBypassRoutePolicy")`).
   - Hardened Reactor permit release in both `TenantAdmissionClient` and `IamMembershipAuthorityClient` with `doOnTerminate` + `doFinally` + `AtomicBoolean` single-release to close the post-timeout `doFinally` race window.
   - Added `GatewayTenantMtlsHandshakeTest` using disposable ephemeral JDK `keytool` certificates in JUnit `@TempDir` against `HttpsServer` enforcing `setNeedClientAuth(true)`:
     - **Positive**: Trusted `gateway-tenant-mtls` `SslBundle` completes TLS mutual auth, delivers `POST /internal/tenant/v1/admission/verify` with `X-Selected-Tenant-Id: 100` and **zero `Authorization` header**, server observes peer principal `CN=alop-gateway`, and client admits `ACTIVE`.
     - **Negative**: `no-client-cert` bundle fails TLS handshake before reaching the HTTP handler (`requestCount == 0`) and fails closed with `GatewayTenantUnavailableException` (503). Zero generated certificate files remain in the repository.
6. **Task 5 — Real MySQL 8.4 + RS256 RSA JWT Lifecycle & Admission Integration Test (`ce7c2e5`)**:
   - Added `IntegrationTenantLifecycleAndAdmissionIT` and updated `scripts/verify_rabbit_mysql_docker.py` to migrate `iam/V3__platform_tenant_lifecycle_permissions.sql` on `alop_schema_it` and `alop_iam_it`.
7. **Fresh Adversarial Code Review & TDD Hardening (`b34ee06`)**:
   - Independent read-only review across `98c4c47..ce7c2e5` returned **0 Critical, 4 Important, 5 Minor, 4 Declined to Judge**.
   - Fixed all 4 Important findings via RED→GREEN TDD:
     1. `TenantLifecycleService.validateReason` now validates raw length (`<= 512`) and rejects raw ASCII control chars (`< 0x20` or `0x7F`) before stripping Unicode whitespace/space characters (`Character.isWhitespace || Character.isSpaceChar`, covering `\u3000` and `\u00A0`).
     2. `TenantLifecycleService.commitCasTransition` now catches `SQLException | RuntimeException | Error`, rolls back on JVM `Error`, and restores `autoCommit` only after confirmed `committed || rolledBack` (eliminating MySQL Connector/J implicit commit on `Error`).
     3. `IntegrationTenantLifecycleAndAdmissionIT` now runs `internalIamServer` with a multi-threaded executor, synchronizes concurrent `suspend` vs `terminate` threads via `CyclicBarrier(2)` immediately after Phase-1 `findById` against real MySQL 8.4 `REPEATABLE READ` to assert **strictly `409 OPTIMISTIC_LOCK_CONFLICT`** + single Outbox payload verification, and adds a real-MySQL Outbox-failure atomic rollback test.
     4. Added `TenantLifecycleConfigurationTest` (Spring `AnnotationConfigApplicationContext` DI wiring for `@Qualifier("tenantEventIdGenerator")` and `@ConditionalOnMissingBean(TenantTerminationReadinessPort.class)`) plus expanded controller `MockMvc` and service Outbox/edge-case coverage.

## Verification Evidence

All commands executed fresh against final verification state (zero failures, zero errors, zero skipped):

| Suite / Gate | Command | Result |
| --- | --- | --- |
| Framework (`common`, `inbox`, `mq`, `outbox`) | `mvn -f backend/pom.xml -pl alop-gateway,alop-iam/alop-iam-server,alop-tenant/alop-tenant-server -am test -B` | **65 / 65 PASS** (`4 + 13 + 41 + 7`) |
| IAM (`alop-iam-server`) | (same reactor) | **140 / 140 PASS** |
| Tenant (`alop-tenant-server`) | (same reactor) | **136 / 136 PASS** |
| Gateway (`alop-gateway`, incl. `GatewayIamMtlsHandshakeTest` & `GatewayTenantMtlsHandshakeTest`) | (same reactor) | **28 / 28 PASS** |
| Real MySQL 8.4 + RabbitMQ 3.13 + RS256 JWT Docker IT | `python scripts/verify_rabbit_mysql_docker.py` | **41 / 41 PASS** (`IntegrationIamMembershipIT` 4, `IntegrationIamPlatformAuthorizationIT` 5, `IntegrationIamTenantProvisioningIT` 7, `IntegrationTenantCreateIT` 14, `IntegrationTenantLifecycleAndAdmissionIT` 5, `IntegrationTenantProvisioningIT` 6); zero leftover containers |
| Static & contract gates | `python scripts/validate_project.py`, `python -m unittest scripts/test_tenant_provisioning_events.py` (9/9), `python -m py_compile scripts/verify_rabbit_mysql_docker.py`, YAML/CSV parse, `git diff --check`, zero `FOR UPDATE`/`LOCK IN SHARE MODE` check, zero cert files | **PASS** |

## Frozen Files Verified Unchanged

- `spec/alop-v7.0/03-database/flyway/iam/V1__init.sql`
- `spec/alop-v7.0/03-database/flyway/tenant/V1__init.sql`
- `spec/alop-v7.0/03-database/flyway/integration/V1__init.sql`
- `spec/alop-v7.0/04-openapi/iam.yaml`
- `spec/alop-v7.0/04-openapi/tenant.yaml`
- `spec/alop-v7.0/10-registries/permissions.yaml`

## Explicit Remaining Gaps & Open Items

- **Per-path mTLS client-identity separation on Tenant port `48100`**: `/internal/tenant/v1/admission/verify` (`alop-gateway`) and `/api/platform/**` currently share one `server.ssl.bundle`; per-path X.509 principal/SAN enforcement (Spring Security X.509 or service mesh SPIFFE policy) and network blocking of external `/internal/**` access are required before production deployment.
- **Remaining `TASK-002` scope**: Package/quota/feature/config/route/branding/support-session CRUD APIs, automated `ACTIVE -> EXPIRED` transition scheduler, real cross-domain `TenantTerminationReadinessPort` adapters, and operational trigger/workflow for `finalizeTermination`.
- **Upcoming roadmap workstreams**: Workstream B (IAM login / logout / me / RS256 token issuance & JWKS publication), Workstream C (IAM tenant RBAC / Organization / ManagementTeam / DataScope / ResourceACL), Workstream D (P1 `alop-asset`), observability metrics/tracing, production cert provisioning, and full Spring Boot/Nacos E2E routing.
