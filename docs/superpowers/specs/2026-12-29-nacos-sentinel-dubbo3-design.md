# ALOP Cloud Nacos + Sentinel + Apache Dubbo 3 (Triple) Architecture Design

> Date: 2026-12-29  
> Scope: Service Registry & Governance (`Nacos` + `Sentinel` + `Apache Dubbo 3 Triple RPC`)  
> Frozen Baseline Guard: `spec/alop-v7.0/` MUST remain untouched (`git diff --exit-code -- spec/alop-v7.0/` exit `0`).

## 1. Goals & Architectural Constraints

1. **Service Registry & Discovery (Nacos)**:
   - Activate `spring-cloud-starter-alibaba-nacos-discovery` across all 22 Java modules (`alop-gateway` + 21 downstream services).
   - Enable `alop-gateway` dynamic `lb://alop-*` routing via Spring Cloud LoadBalancer, preserving HTTPS mTLS for `alop-iam` (`48101`) and `alop-tenant` (`48100`) using Nacos `secure=true` metadata.
   - Use Nacos Config strictly for **non-secret dynamic governance rules** (Sentinel `ALOP_SENTINEL_GROUP` JSON rules). Per `spec/alop-v7.0/09-operations/deployment.md`, **zero secrets/passwords/private keys** may ever be stored in Nacos.
2. **Three-Layer Traffic Governance (Sentinel 1.8.9)**:
   - **Layer 1 — Gateway (`alop-gateway` WebFlux)**: `spring-cloud-alibaba-sentinel-gateway` route-level rate limiting & degradation returning standard ALOP JSON envelope (`429 RATE_LIMITED` / `503 SERVICE_DEGRADED` + `X-Trace-Id`).
   - **Layer 2 — Downstream Web MVC (`alop-spring-boot-starter-sentinel`)**: Servlet/MVC QPS limiting, slow-call/error-ratio circuit breaking, Micrometer `alop.sentinel.blocked` metrics, local YAML baseline rules + optional Nacos dynamic rule datasource.
   - **Layer 3 — Dubbo 3 RPC (`alop-spring-boot-starter-rpc`)**: `sentinel-apache-dubbo3-adapter` provider/consumer protection with fail-closed fallback (`RATE_LIMITED` / `DEPENDENCY_UNAVAILABLE`).
   - **Financial Safety Invariant**: Sentinel fallbacks NEVER return fake success, NEVER bypass auth/tenant checks, and NEVER trigger blind retries on `UNKNOWN` payment/refund/invoice states.
3. **Remote Procedure Call (Apache Dubbo 3.3.8 Triple)**:
   - Protocol: `tri` (Dubbo 3 Triple over HTTP/2), deterministic ports `20800..20820` mapped 1:1 to HTTP ports `48100..48120`, `qos-enable=false`, **`retries=0`** (fail-fast, never auto-retry financial mutations!).
   - Security & Multi-Tenant Propagation: `AlopDubboConsumerAuthFilter` attaches `x-internal-token`, `x-tenant-id`, `x-trace-id`, `x-caller-service`; `AlopDubboProviderAuthFilter` enforces fail-closed constant-time `InternalTokenVerifier` + single positive `x-tenant-id` (with explicit method allowlist for platform/cross-tenant calls), strips `x-internal-token` after verification, binds MDC `traceId`, and cleans up in `finally`.
   - Dual-Mode Zero-Regression Rollout: RPC consumers switch cleanly between Dubbo 3 (`alop.rpc.enabled=true`) and existing HTTP `/internal/**` adapters (`alop.rpc.enabled=false`, default for isolated tests). Existing `/internal/**` REST endpoints remain intact for backward compatibility and direct health/ops probes.

## 2. Version Alignment Matrix (BOM Precedence)

`alop-dependencies/pom.xml` imports BOMs in strict precedence order (first wins):
1. `spring-boot-dependencies:3.5.0` (pins `prometheus-metrics-*:1.3.6`)
2. `spring-cloud-dependencies:2025.0.0`
3. `spring-cloud-alibaba-dependencies:2025.0.0.0` (pins `nacos-client:3.0.3`, `sentinel-*:1.8.9`)
4. Explicit artifact management for `org.apache.dubbo` (`dubbo`, `dubbo-spring-boot-starter`, `dubbo-spring-boot-3-autoconfigure`, `dubbo-nacos-spring-boot-starter` at `3.3.8`) and `com.alibaba.fastjson2:fastjson2:2.0.58` (avoiding `dubbo-bom:3.3.8`, which imports `prometheus-metrics-bom:1.7.0` and breaks Spring Boot 3.5.0 Prometheus `1.3.6`).
5. Explicit management of `com.alibaba.csp:sentinel-apache-dubbo3-adapter:1.8.9` excluding transitive `org.apache.dubbo:dubbo:3.0.9`.

> **Serialization Rule**: Dubbo 3.3.8 Triple enables FastJSON2 JSONB `WriteClassName` + `NotWriteHashMapArrayListClassName`. All RPC Java 21 `record` `List` fields must normalize with `new ArrayList<>(...)` (never `List.copyOf`/`List.of`).
> **Registry Discovery Rule**: All 21 services set `dubbo.registry.register-mode: all` and `dubbo.application.protocol: tri` for boot-order-independent discovery and rolling restarts.

## 3. Deterministic Dubbo 3 Triple Port Allocation

| Service | HTTP Port | Dubbo Triple Port | RPC Role |
| --- | --- | --- | --- |
| `alop-tenant` | 48100 | 20800 | Provider/Consumer |
| `alop-iam` | 48101 | 20801 | Provider/Consumer |
| `alop-organization` | 48102 | 20802 | **Provider** (`OrganizationDataScopeRpcService`) |
| `alop-infra` | 48103 | 20803 | Ready |
| `alop-workflow` | 48104 | 20804 | **Provider** (`WorkflowApprovalRpcService`) |
| `alop-asset` | 48105 | 20805 | **Provider** (`AssetReservationVerifyRpcService`) + Consumer (`Organization`) |
| `alop-reservation` | 48106 | 20806 | **Provider** (`ReservationCommitRpcService`) + Consumer (`Asset`) |
| `alop-crm` | 48107 | 20807 | Consumer (`Organization`) |
| `alop-agreement` | 48108 | 20808 | Consumer (`Finance`, `Reservation`, `Workflow`) |
| `alop-billing` | 48109 | 20809 | Consumer (`Organization`) |
| `alop-tax` | 48110 | 20810 | Ready |
| `alop-payment` | 48111 | 20811 | **Provider** (`PaymentInternalRpcService`) + Consumer (`Finance`, `Workflow`) |
| `alop-finance` | 48112 | 20812 | **Provider** (`FinanceInternalRpcService`) + Consumer (`Payment`, `Workflow`) |
| `alop-invoice` | 48113 | 20813 | Consumer (`Finance`) |
| `alop-ap` | 48114 | 20814 | Consumer (`Payment`) |
| `alop-owner-settlement` | 48115 | 20815 | Ready |
| `alop-notification` | 48116 | 20816 | Ready |
| `alop-operations` | 48117 | 20817 | Consumer (`Workflow`) |
| `alop-search` | 48118 | 20818 | Ready |
| `alop-file` | 48119 | 20819 | Ready |
| `alop-integration` | 48120 | 20820 | Ready |

## 4. Phased Delivery (Small Atomic Commits)

1. **Commit 1**: Design doc + `alop-dependencies` BOM + `alop-spring-boot-starter-sentinel` + `alop-spring-boot-starter-rpc` (with unit + real in-process Dubbo 3 Triple + Sentinel flow-block tests).
2. **Commit 2**: `alop-gateway` Nacos `lb://` discovery (incl. mTLS HTTPS metadata) + Sentinel WebFlux gateway governance & tests.
3. **Commit 3**: Core Dubbo 3 Triple RPC contracts, providers & dual-mode consumers across Organization, Workflow, Finance, Payment, Invoice, Agreement, Operations, Asset, Reservation, CRM, Billing, AP.
4. **Commit 4**: Roll out Nacos/Sentinel/Dubbo starter dependencies & YAML configuration across all 21 backend services.
5. **Commit 5**: Docker Compose (`nacos` + `sentinel-dashboard`), Nacos Sentinel rule templates & seeder, K8s manifests, Loop 10 E2E verifier & `PROGRESS.md` update.
