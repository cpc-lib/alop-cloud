# TASK-001: JWT / IAM / Gateway Membership Verification Bridge & mTLS Evidence Report

> **Scope Statement:** This report covers the **TASK-001 security bridge slice** (live IAM membership verification between `alop-gateway` and `alop-iam-server` plus repeatable ephemeral-cert mTLS handshake evidence). It does **not** claim full TASK-001 completion,全域 tenant isolation, or ALOP Cloud V7.0 production readiness.

## Summary of Delivered Commits

Executed per `docs/superpowers/specs/2026-10-25-task-001-jwt-iam-gateway-bridge-design.md`, `docs/superpowers/plans/2026-10-25-task-001-jwt-iam-gateway-bridge.md`, and `docs/superpowers/plans/2026-10-25-task-001-mtls-handshake-evidence.md`:

1. **Task 1 — ADR-002 Internal Membership Contract (`a8695c5`)**:
   - Accepted `docs/architecture/ADR-PROPOSAL-002-JWT-IAM-MEMBERSHIP-VERIFICATION.md` for `POST /internal/iam/v1/membership/verify` over mTLS (`alop-gateway`), keeping public `spec/alop-v7.0/04-openapi/iam.yaml` and frozen V1 DDL untouched.
   - Registered `IAM-GATEWAY-AUTH-001` in `spec/alop-v7.0/11-codegen/TRACEABILITY-MATRIX.csv` (with `iam-internal.yaml` and `API-CATALOG.yaml` already declaring `verifyMembershipForGateway` from `abc4ff5`, then extended with `MembershipVerificationError` schemas for 401/403/503 in `38f7e73`).
2. **Task 2 — IAM Internal Membership Verification Endpoint (`c23e3f8`)**:
   - Added `MembershipVerificationResponse` and `MembershipVerificationError` DTOs in `alop-iam-api`.
   - Implemented `MembershipAuthority`, `JdbcMembershipAuthority` (live `ACTIVE` query on IAM-owned `platform_user` + `tenant_user_membership`, zero positive cache, zero cross-DB read), `JwtMembershipAuthenticator`, `MembershipVerificationPort`, `MembershipVerificationService`, `MembershipVerificationController`, shared `IamJwtConfiguration` (preventing `JwtDecoder` bean collisions with `IamPlatformAuthorizationConfiguration`), and `server.ssl.bundle` + `server.ssl.client-auth: need` in `alop-iam-server/src/main/resources/application.yml`.
3. **Task 3 — Gateway Fail-Closed Filter, mTLS Client & Real mTLS Handshake Test (`c4de733`)**:
   - Implemented `GatewayMembershipAuthority`, `GatewayMembershipAuthenticationException`, `GatewayIamUnavailableException`, `GatewayJwtProperties`, `IamMembershipClientProperties`, `GatewayAuthRoutePolicy`, `IamMembershipAuthorityClient` (500ms default timeout, 128 default max in-flight CAS cap, single-release permits, zero retries, zero positive cache, identity cross-check), `GatewayJwtTenantFilter` (case-insensitive header scrubbing of `X-User-Id`/`X-Membership-Id`/`X-Alop-*` + `TENANT_CONTEXT_ATTRIBUTE` scrubbing on both public and protected paths, exact raw-vs-normalized public-route check, local RS256 verification, exchange-attribute-only `TenantContext`, untouched downstream exception propagation), and `GatewayTenantSecurityConfiguration` (`https://` enforcement, `Redirect.NEVER`, `HTTPS` endpoint identification, `SslBundles` JDK `HttpClient`, bounded codecs).
   - Added `GatewayIamMtlsHandshakeTest` generating disposable ephemeral JDK `keytool` certificates (CA, `localhost` server cert with SAN, `CN=alop-gateway` client cert) in JUnit `@TempDir` against `HttpsServer` enforcing `setNeedClientAuth(true)`:
     - **Positive**: Trusted `gateway-iam-mtls` `SslBundle` completes TLS mutual auth, delivers `POST /internal/iam/v1/membership/verify` with `Authorization: Bearer signed` and `X-Selected-Tenant-Id: 100`, server observes peer principal `CN=alop-gateway`, and client returns verified `TenantContext(100, 1001, 42)`.
     - **Negative**: `no-client-cert` bundle (trusting CA but presenting no client cert) fails TLS handshake and fails closed with `GatewayIamUnavailableException` (503). Zero generated certificate files remain in the repository.
4. **Task 4 — Real MySQL 8.4 + RS256 RSA JWT Integration Test (`35b79de`)**:
   - Added `IntegrationIamMembershipIT` and wired it into `scripts/verify_rabbit_mysql_docker.py`.
   - Verified over real MySQL 8.4 (`alop_schema_it`) + real 2048-bit RS256 JWTs + live loopback HTTP: active membership admission (with and without optional RFC 7519 `iat`), immediate rejection upon disabling `tenant_user_membership` or `platform_user`, Tenant A/B isolation (wrong selector, cross-user membership, stale membershipId), 401 rejections for untrusted signature/wrong `iss`/wrong `aud`/expired/future `nbf`/missing `membershipId`/bad headers without echoing tokens, and fail-closed `503 IAM_UNAVAILABLE` on DB outage without leaking SQL details.
5. **Fresh Code Review & TDD Hardening (`38f7e73`)**:
   - Qualified `iamMembershipWebClient` with `@Qualifier("iamMembershipWebClient")` in `GatewayTenantSecurityConfiguration` so additional `WebClient` beans coexist without `NoUniqueBeanDefinitionException` or bean leakage.
   - Added `256KB` response byte cap (`Content-Length` + `BoundedInputStream`) and `HttpClient.Redirect.NEVER` to IAM's JWKS `RestTemplate` (`IamJwtConfiguration`).
   - Added explicit `MembershipVerificationError` JSON schemas to `401`/`403`/`503` responses in `spec/alop-v7.0/04-openapi/iam-internal.yaml`.
   - Eliminated tautological startup assertions in `GatewayStartupSecurityTest` and closed test blind spots for permit release on cancel/timeout/errors/sync-throw, mixed-case headers, public-route bypass vectors, duplicate headers, `ClaimAccessor` traps, oversized Bearer tokens, and unexpected runtime failures.

## Verification Evidence

All commands executed fresh against final verification state (zero failures, zero errors, zero skipped):

| Suite / Gate | Command | Result |
| --- | --- | --- |
| Framework (`common`, `inbox`, `mq`, `outbox`) | `mvn -f backend/pom.xml -pl alop-gateway,alop-iam/alop-iam-server,alop-tenant/alop-tenant-server -am test -B` | **65 / 65 PASS** (`4 + 13 + 41 + 7`) |
| Gateway (`alop-gateway`, incl. `GatewayIamMtlsHandshakeTest`) | (same reactor) | **21 / 21 PASS** (`GatewayIamMtlsHandshakeTest` 1, `GatewayJwtTenantFilterTest` 8, `GatewayStartupSecurityTest` 8, `IamMembershipAuthorityClientTest` 4) |
| IAM (`alop-iam-server`) | (same reactor) | **140 / 140 PASS** |
| Tenant (`alop-tenant-server`) | (same reactor) | **105 / 105 PASS** |
| Real MySQL 8.4 + RabbitMQ 3.13 + RS256 JWT Docker IT | `python scripts/verify_rabbit_mysql_docker.py` | **36 / 36 PASS** (`IntegrationIamMembershipIT` 4, `IntegrationIamPlatformAuthorizationIT` 5, `IntegrationIamTenantProvisioningIT` 7, `IntegrationTenantCreateIT` 14, `IntegrationTenantProvisioningIT` 6); zero leftover containers |
| Project validation, event contracts, YAML/CSV, whitespace | `python scripts/validate_project.py`, `python -m unittest scripts/test_tenant_provisioning_events.py`, `python -m py_compile scripts/verify_rabbit_mysql_docker.py`, YAML/CSV parse, `git diff --check` | **PASS** |

## Frozen Files Verified Unchanged

- `spec/alop-v7.0/03-database/flyway/iam/V1__init.sql`
- `spec/alop-v7.0/03-database/flyway/tenant/V1__init.sql`
- `spec/alop-v7.0/03-database/flyway/integration/V1__init.sql`
- `spec/alop-v7.0/04-openapi/iam.yaml`
- `spec/alop-v7.0/04-openapi/tenant.yaml`

## Explicit Remaining Gaps & Open Items

- **`SPEC-GAP-TASK-001-002`** remains open for full JWT TTL/clock-skew/JWKS rotation/revocation policy, finalized public-route inventory, and production mTLS deployment policy.
- **Per-endpoint mTLS client-identity separation on IAM port `48101`**: `/internal/iam/v1/membership/verify` (`alop-gateway`) and `/internal/iam/v1/platform/authorize` (`platformServiceMtls`) currently share one `server.ssl.bundle`; per-path X.509 principal/SAN enforcement (Spring Security X.509 or service mesh SPIFFE policy) is required before production shared-truststore deployment.
- **Out of this slice**: Tenant Core lifecycle (`ACTIVE`/`SUSPENDED`/`TERMINATED`, `TASK-002`), login/refresh/JWKS issuance, RBAC/DataScope/ResourceACL, observability metrics/tracing, production cert provisioning, and full Spring Boot/Nacos E2E runtime verification.
