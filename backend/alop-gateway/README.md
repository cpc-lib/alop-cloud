# alop-gateway

ALOP Cloud V7.0 API Gateway module implementing the **TASK-001** fail-closed JWT + live IAM Membership verification bridge (ADR-002).

## Implemented Security Bridge

- **`GatewayJwtTenantFilter`** (`Ordered.HIGHEST_PRECEDENCE`):
  - Scrubs spoofable identity headers (`X-User-Id`, `X-Membership-Id`, `X-Alop-*`, case-insensitive) and any pre-existing `TenantContext` exchange attribute before both public and authenticated routing.
  - Enforces exact-match public routes via `GatewayAuthRoutePolicy` (rejects wildcards, query/fragment/percent encodings, relative `.`/`..` segments, and raw-vs-normalized path mismatches). Unconfigured paths default to full JWT + IAM verification.
  - Validates single visible-ASCII `Bearer <token>` (`1..8192` chars) and positive decimal `X-Tenant-Id` before invoking `ReactiveJwtDecoder`.
  - Independently validates RS256 `alg`, `iss`, `aud`, `exp`/`nbf`/`iat` (preserving omitted RFC 7519 `iat` without synthetic `iat` injection), `sub`, `tenantId`, and `membershipId` directly from raw claims; rejects invalid JWTs with `401 TENANT_CONTEXT_REQUIRED` and `tokenTenantId != X-Tenant-Id` with `403 TENANT_ACCESS_DENIED` without calling IAM.
  - Delegates live verification to `GatewayMembershipAuthority` (`IamMembershipAuthorityClient`), attaches minimal `TenantContext` **only** to `ServerWebExchange` attribute `GatewayJwtTenantFilter.TENANT_CONTEXT_ATTRIBUTE` (never emits downstream spoofable identity headers), and maps failures to `401` / `403` / `503 IAM_UNAVAILABLE` without swallowing downstream filter exceptions or echoing tokens.
- **`IamMembershipAuthorityClient`**:
  - Calls `POST /internal/iam/v1/membership/verify` over HTTPS/mTLS with `Authorization: Bearer <token>` and `X-Selected-Tenant-Id: <tenantId>` (no request body).
  - Enforces bounded concurrency (`alop.security.iam.max-in-flight`, default `128`, range `1..1024`, fail-fast `503` when saturated with atomic single-release on completion/error/cancel), hard response timeout (`alop.security.iam.verify-timeout`, default `500ms`, range `1ms..5s`), `16KB` response body cap, `HttpClient.Redirect.NEVER`, explicit `HTTPS` endpoint identification, zero retries, and zero positive caching.
  - Verifies returned `(userId, tenantId, membershipId)` match the selected tenant and verified JWT claims before admitting the request.
- **`GatewayTenantSecurityConfiguration`**:
  - Fails startup unless all required HTTPS/JWT/IAM/SSL-bundle properties are explicitly configured and non-placeholder, and scopes the IAM mTLS `WebClient` with `@Qualifier("iamMembershipWebClient")` so additional `WebClient` beans can coexist safely.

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

## Remaining Boundaries (Not Complete)

This module delivers the TASK-001 Gateway-to-IAM live membership verification slice only. Still outside this slice:

- Tenant Core lifecycle admission (`ACTIVE`/`SUSPENDED`/`TERMINATED`, belongs to `TASK-002`);
- Downstream independent JWT/RBAC/DataScope/ResourceACL enforcement;
- Login, token refresh/revocation, and JWKS issuance/rotation;
- Production certificate provisioning, mesh/network policies blocking external access to `/internal/**`, observability metrics/tracing, and full Spring Boot/Nacos E2E routing.
