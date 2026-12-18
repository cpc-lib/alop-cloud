# alop-gateway

ALOP Cloud V7.0 API Gateway module implementing:

- **TASK-001**: Fail-closed local RS256 JWT + live IAM Membership verification bridge (ADR-002).
- **TASK-002 (Gateway Admission Slice)**: Parallel live mTLS Tenant Core `ACTIVE` lifecycle admission (`POST /internal/tenant/v1/admission/verify`) with deterministic IAM-first anti-oracle precedence and exact callback/settlement bypass-path controls.

## Implemented Security Bridge

- **`GatewayJwtTenantFilter`** (`Ordered.HIGHEST_PRECEDENCE`):
  - Scrubs spoofable identity headers (`X-User-Id`, `X-Membership-Id`, `X-Alop-*`, case-insensitive) and any pre-existing `TenantContext` exchange attribute before public, bypassed, and authenticated routing.
  - Enforces exact-match `public-paths` and `bypass-paths` via distinct qualified `GatewayAuthRoutePolicy` beans (`@Qualifier("publicRoutePolicy")` and `@Qualifier("tenantBypassRoutePolicy")`), rejecting wildcards, query/fragment/percent encodings, relative `.`/`..` segments, and raw-vs-normalized path mismatches. Unconfigured paths default to full JWT + IAM + Tenant verification.
  - Validates single visible-ASCII `Bearer <token>` (`1..8192` chars) and positive decimal `X-Tenant-Id` before invoking `ReactiveJwtDecoder`.
  - Independently validates RS256 `alg`, `iss`, `aud`, `exp`/`nbf`/`iat` (preserving omitted RFC 7519 `iat` without synthetic `iat` injection), `sub`, `tenantId`, and `membershipId` directly from raw claims; rejects invalid JWTs with `401 TENANT_CONTEXT_REQUIRED` and `tokenTenantId != X-Tenant-Id` with `403 TENANT_ACCESS_DENIED` without calling IAM or Tenant.
  - On standard authenticated routes, invokes `GatewayMembershipAuthority` (`IamMembershipAuthorityClient`) and `GatewayTenantAdmissionAuthority` (`TenantAdmissionClient`) **in parallel** (`Mono.zip`) and resolves outcomes with **deterministic IAM-first anti-oracle precedence**: IAM `401` / `403` / `503` always takes precedence over Tenant `403 TENANT_DISABLED` or `503 TENANT_UNAVAILABLE` so unauthorized or revoked callers cannot probe tenant lifecycle state.
  - On exact-matched `bypass-paths` (e.g. explicitly registered settlement/callback routes), skips only the Tenant lifecycle admission check while **still enforcing** header scrubbing, RS256 JWT validation, and live IAM membership verification.
  - Attaches minimal `TenantContext` **only** to `ServerWebExchange` attribute `GatewayJwtTenantFilter.TENANT_CONTEXT_ATTRIBUTE` (never emits downstream spoofable identity headers), and maps failures to `401` / `403` / `503 IAM_UNAVAILABLE` / `503 TENANT_UNAVAILABLE` without swallowing downstream filter exceptions or echoing tokens.
- **`IamMembershipAuthorityClient`**:
  - Calls `POST /internal/iam/v1/membership/verify` over HTTPS/mTLS with `Authorization: Bearer <token>` and `X-Selected-Tenant-Id: <tenantId>` (no request body).
  - Enforces bounded concurrency (`alop.security.iam.max-in-flight`, default `128`, range `1..1024`, fail-fast `503` when saturated with `doOnTerminate` + `doFinally` + `AtomicBoolean` single-release), hard response timeout (`alop.security.iam.verify-timeout`, default `500ms`, range `1ms..5s`), `16KB` response body cap, `HttpClient.Redirect.NEVER`, explicit `HTTPS` endpoint identification, zero retries, and zero positive caching.
  - Verifies returned `(userId, tenantId, membershipId)` match the selected tenant and verified JWT claims before admitting the request.
- **`TenantAdmissionClient`**:
  - Calls `POST /internal/tenant/v1/admission/verify` over HTTPS/mTLS with `X-Selected-Tenant-Id: <tenantId>` only (**never forwards `Authorization`** or request body).
  - Enforces bounded concurrency (`alop.security.tenant.max-in-flight`, default `128`, range `1..1024`, fail-fast `503 TENANT_UNAVAILABLE` when saturated with `doOnTerminate` + `doFinally` + `AtomicBoolean` single-release), hard response timeout (`alop.security.tenant.verify-timeout`, default `500ms`, range `1ms..5s`), `16KB` response body cap, `HttpClient.Redirect.NEVER`, explicit `HTTPS` endpoint identification, zero retries, and zero positive caching.
  - Validates HTTP `200` body strictly (`tenantId == selectedTenantId`, `status == "ACTIVE"`, `acceptsBusinessTraffic == true`); maps `403`/`404` to `403 TENANT_DISABLED` and `400`/`5xx`/transport/timeout/corrupt payload to `503 TENANT_UNAVAILABLE`.
- **`GatewayTenantSecurityConfiguration`**:
  - Fails startup unless all required HTTPS/JWT/IAM/Tenant/SSL-bundle properties are explicitly configured and non-placeholder.
  - Scopes internal mTLS `WebClient` and route policy beans with explicit qualifiers (`@Qualifier("iamMembershipWebClient")`, `@Qualifier("tenantAdmissionWebClient")`, `@Qualifier("publicRoutePolicy")`, `@Qualifier("tenantBypassRoutePolicy")`) so beans coexist safely without `-parameters` bytecode assumptions.

## Required Runtime Configuration

Configure via environment variables or external secrets (no certificates or keys are bundled in the repository):

- `ALOP_GATEWAY_JWK_SET_URI` (`https://...`, non-blank host, no userInfo/fragment)
- `ALOP_GATEWAY_JWT_ISSUER`
- `ALOP_GATEWAY_JWT_AUDIENCE`
- `ALOP_GATEWAY_JWK_TIMEOUT` (default `3s`, range `100ms..10s`)
- `ALOP_IAM_BASE_URL` (`https://...`, root path only, no userInfo/query/fragment)
- `ALOP_IAM_CLIENT_SSL_BUNDLE` (Spring Boot `spring.ssl.bundle.*` name supplying client keystore + trusted IAM CA)
- `ALOP_IAM_VERIFY_TIMEOUT` (default `500ms`, range `1ms..5s`)
- `ALOP_IAM_VERIFY_MAX_IN_FLIGHT` (default `128`, range `1..1024`)
- `ALOP_TENANT_BASE_URL` (`https://...`, root path only, no userInfo/query/fragment)
- `ALOP_TENANT_CLIENT_SSL_BUNDLE` (Spring Boot `spring.ssl.bundle.*` name supplying client keystore + trusted Tenant CA)
- `ALOP_TENANT_VERIFY_TIMEOUT` (default `500ms`, range `1ms..5s`)
- `ALOP_TENANT_VERIFY_MAX_IN_FLIGHT` (default `128`, range `1..1024`)
- Optional exact-path lists: `alop.security.iam.public-paths` (default `[]`) and `alop.security.tenant.bypass-paths` (default `[]`)

## Remaining Boundaries (Not Complete)

This module delivers the TASK-001 IAM membership bridge and the TASK-002 live Tenant `ACTIVE` admission slice only. Still outside this slice:

- Downstream independent JWT/RBAC/DataScope/ResourceACL enforcement;
- Login, token issuance/refresh/revocation, and JWKS publication/rotation;
- Production certificate provisioning, mesh/network policies blocking external access to `/internal/**`, observability metrics/tracing, and full Spring Boot/Nacos E2E routing.
