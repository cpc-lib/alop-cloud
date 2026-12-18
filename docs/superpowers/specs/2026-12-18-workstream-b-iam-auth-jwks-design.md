# 方向 B：IAM 登录、RS256 签发、DB 加密密钥轮换、JWKS 与 Redis 会话撤销设计

**状态：已批准**

**范围：M0 可登录里程碑（路线顺序 A → B → C → D 中的 B）**

**日期：2026-12-18**

---

## 1. 意图与背景

ALOP Cloud V7.0 已具备：
- `TASK-004`：Tenant v2 幂等创建与初始化 Saga；
- `TASK-003`：IAM 独立平台授权（`POST /internal/iam/v1/platform/authorize`）；
- `TASK-001` 安全桥接切片：Gateway 本地 RS256 验签 + IAM 实时 Membership 核验（`POST /internal/iam/v1/membership/verify`）与 mTLS 握手证据；
- `TASK-002` 生命周期与准入切片：无 `SELECT ... FOR UPDATE` 乐观锁租户挂起/恢复/注销与 Gateway 并行 mTLS 租户 `ACTIVE` 准入。

当前缺少真实身份签发闭环：系统尚无账号密码登录、RS256 Access Token 签发、JWKS 公钥发布、登出即时撤销与当前身份查询接口。本切片在不修改任何冻结 V1 DDL、冻结公开 OpenAPI（`iam.yaml`、`tenant.yaml`）、`permissions.yaml` 或既有未提交基线文件的前提下，打通以下闭环：

1. **Redis 会话与实时撤销**：登录写入 Redis 会话，`logout` 立即撤销，`GET /api/admin/v1/auth/me` 与既有 `POST /internal/iam/v1/membership/verify` 实时核验 Redis 会话（Redis 不可用 fail-closed 返回 `503`）。
2. **数据库加密 RSA 密钥对与 JWKS 发布**：新增 `iam/V4__iam_signing_key.sql` 存储 AES-256-GCM 加密的 RSA 私钥与公钥 PEM（外部注入 256-bit 主密钥 `ALOP_IAM_KEY_ENCRYPTION_KEY`，零 `FOR UPDATE` 乐观锁轮换），并暴露 `GET /.well-known/jwks.json` 仅发布 `ACTIVE` 与 `VERIFY_ONLY` 公钥。
3. **Tenant 内部 mTLS 批量目录查询**：在 `alop-tenant-server` 新增 `POST /internal/tenant/v1/directory/batch-query`（登记于 `tenant-internal.yaml`），供 `alop-iam-server` 在 `login` 与 `/auth/me` 实时拉取 `tenantCode`/`tenantName`/`status`，严格遵守零跨库读。

---

## 2. 硬性约束与非目标

### 2.1 硬性约束
- **零 `SELECT ... FOR UPDATE` / `LOCK IN SHARE MODE`**：所有新增 SQL 与仓储方法均不得使用悲观行锁；密钥状态流转统一使用乐观 CAS（`WHERE kid = ? AND status = ? AND version = ?`）。
- **冻结与基线零触碰**：不修改 3 份冻结 V1 DDL、`iam.yaml`、`tenant.yaml`、`permissions.yaml` 及既有未提交基线文件。
- **零硬编码密钥/证书**：不向仓库提交任何私钥、主密钥或证书文件；主密钥与 TLS bundle 必须通过外部配置注入，缺失或格式非法时启动 fail-fast。

### 2.2 非目标（Out of Scope）
- Refresh Token 签发与换新接口（冻结 `iam.yaml` 未定义 `/auth/refresh`，`LoginResponse.refreshToken` 置 `null`）。
- 验证码服务集成（`captchaToken` 保留字段解析但不接第三方验证码）、登录失败次数锁定策略、MFA、找回密码。
- `PUT /api/admin/v1/auth/me/profile` 及租户内用户/角色/组织/DataScope CRUD（归属方向 C）。
- 全系统生产就绪与生产 KMS/HSM 托管集成（本切片使用外部环境变量注入 AES-256-GCM 主密钥）。

---

## 3. 核心架构与详细设计

### 3.1 数据库加密 RSA 密钥对与 JWKS 发布（`iam/V4`）

1. **增量迁移 `spec/alop-v7.0/03-database/flyway/iam/V4__iam_signing_key.sql`**：
   - 表 `iam_signing_key`：
     - `kid VARCHAR(64) PRIMARY KEY`
     - `algorithm VARCHAR(16) NOT NULL DEFAULT 'RS256'`
     - `public_key_pem TEXT NOT NULL`
     - `private_key_ciphertext TEXT NOT NULL`（Base64 编码的 `12B random IV || AES-256-GCM ciphertext || 16B auth tag`，AAD 绑定 `kid + ":" + algorithm`）
     - `status VARCHAR(16) NOT NULL`（`ACTIVE` | `VERIFY_ONLY` | `RETIRED`）
     - `created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3)`
     - `activated_at DATETIME(3) NULL`
     - `retired_at DATETIME(3) NULL`
     - `version INT NOT NULL DEFAULT 0`
     - `KEY idx_signing_key_status(status, created_at)`
2. **主密钥加密服务（`AesGcmPrivateKeyCipher`）**：
   - 配置 `alop.security.auth.key-encryption-key`（环境变量 `ALOP_IAM_KEY_ENCRYPTION_KEY`，严格要求 Base64 解码后为 32 字节 / 256-bit）。
   - 加密时为每把私钥生成独立 `SecureRandom` 12 字节 IV，使用 `AES/GCM/NoPadding`（128-bit tag）并绑定 `AAD = kid + ":" + algorithm`。
   - 解密失败或密文篡改时立即 fail-closed 抛出异常，不泄露密文或主密钥。
3. **密钥管理与轮换服务（`IamSigningKeyService`）**：
   - **签发取钥**：查询 `status = 'ACTIVE'` 的最新有效密钥，解密 PKCS#8 私钥用于 RS256 签名并写入 JWT Header `kid`；若无 `ACTIVE` 密钥则 fail-closed 返回 `503 IAM_UNAVAILABLE`。
   - **安全轮换（无 `FOR UPDATE`）**：生成新 2048-bit RSA 密钥对并加密入库为 `ACTIVE`，同时以乐观 CAS（`WHERE kid = ? AND status = 'ACTIVE' AND version = ?`）将旧 `ACTIVE` 降级为 `VERIFY_ONLY`；退役时将 `VERIFY_ONLY` CAS 更新为 `RETIRED`。
4. **JWKS 公开端点（`GET /.well-known/jwks.json`）**：
   - 读取 `status IN ('ACTIVE', 'VERIFY_ONLY')` 的记录，解析 `public_key_pem` 构造标准 RFC 7517 JSON：`{ "keys": [{ "kty": "RSA", "use": "sig", "alg": "RS256", "kid": "...", "n": "...", "e": "..." }] }`。
   - 仅返回公钥参数，严禁输出私钥字段；设置 `Cache-Control: public, max-age=300`；DB 不可用时 fail-closed 返回 `503`。

### 3.2 Redis 会话与实时撤销（Fail-Closed）

1. **依赖与配置**：
   - 在 `backend/alop-iam/alop-iam-server/pom.xml` 引入 `org.springframework.boot:spring-boot-starter-data-redis`。
   - 配置 `alop.security.auth.access-token-ttl`（默认 `1800s`，范围 `60s..86400s`）、Redis Key 前缀 `alop:iam:session:{jti}`。
2. **会话存储模型（`RedisAuthSessionStore`）**：
   - 登录成功时生成高熵 UUID `jti`，以 `SET alop:iam:session:{jti} <json> EX <ttlSeconds>` 写入 `{ sessionId, userId, tenantId, membershipId, issuedAt, expiresAt }`。
   - `POST /api/admin/v1/auth/logout`：校验当前 Bearer JWT（含 `jti`），执行 `DEL alop:iam:session:{jti}`（幂等，若会话已不存在或已撤销，仅当 JWT 本身合法时返回 `200`；JWT 非法则返回 `401`）。
   - **实时核验联动**：
     - `GET /api/admin/v1/auth/me` 校验 JWT 签名/声明后，必须验证 `alop:iam:session:{jti}` 存在且 `(userId, tenantId, membershipId)` 与 JWT 一致。
     - 既有 `POST /internal/iam/v1/membership/verify` 同步接入 `AuthSessionStore`：当 JWT 携带 `jti` 时，必须验证 Redis 会话存在且身份三元组匹配（不匹配或已登出返回 `401`）；当 `alop.security.auth.require-session-jti=true`（默认开启，可为纯无状态历史单测显式关闭）时，缺失 `jti` 直接拒绝 `401`。
     - **Fail-Closed**：Redis 连接/超时/命令异常一律返回 `503 IAM_UNAVAILABLE`，绝不放行。

### 3.3 Tenant 内部 mTLS 批量目录查询（零跨库读）

1. **契约（`spec/alop-v7.0/04-openapi/tenant-internal.yaml` 增量新增）**：
   - `POST /internal/tenant/v1/directory/batch-query`（`operationId: batchQueryTenantDirectoryForIam`，`security: [iamMtls: []]`）。
   - 请求体：`{ "tenantIds": [1001, 1002] }`（非空、去重后最多 100 个正整数 ID）。
   - 响应 `200`：`{ "tenants": [{ "tenantId": 1001, "tenantCode": "acme", "tenantName": "Acme Corp", "status": "ACTIVE" }] }`；非法请求 `400`；DB 故障 `503 TENANT_UNAVAILABLE`。
2. **`alop-tenant-server` 实现**：
   - `JdbcTenantDirectoryRepository`：无锁点查 `SELECT id, tenant_code, tenant_name, status FROM tenant WHERE id IN (?, ...)`。
   - `TenantDirectoryInternalController`：校验入参并映射 `200/400/503`。
3. **`alop-iam-server` 客户端（`TenantDirectoryClient`）**：
   - HTTPS/mTLS（独立 `@Qualifier("iamTenantDirectoryClient")`，`Redirect.NEVER`，`HTTPS` 主机名校验，默认 `500ms` 超时，`16KB` 响应上限，零重试，零正向缓存）。
   - 调用失败/超时/非 200 一律 fail-closed 返回 `503 IAM_UNAVAILABLE`。

### 3.4 冻结 V1 认证 REST 端点（`iam.yaml`）

1. **`POST /api/admin/v1/auth/login`**：
   - 入参 `LoginRequest { account, password, captchaToken?, tenantCode? }`：校验 `account`（1..128）与 `password`（1..256）非空。
   - 密码验证：使用 `BCryptPasswordEncoder` 常量时间比对 `platform_user.password_hash`（用户不存在时亦执行一次虚拟 BCrypt 校验防计时侧信道）；用户不存在、密码错误或 `platform_user.status != 'ACTIVE'` 均统一返回 `401`（防账号枚举）。
   - 租户成员解析：查询用户所有 `ACTIVE` `tenant_user_membership`，调用 `TenantDirectoryClient` 批量获取 `tenantCode`/`tenantName`/`status`：
     - 若传入 `tenantCode`，选择匹配的 `ACTIVE` 成员与 `ACTIVE` 租户（无权或租户非 `ACTIVE` 返回 `403`）；
     - 若未传 `tenantCode`，选择第一个 `ACTIVE` 租户对应的成员（若无任何可用租户成员返回 `403`）。
   - 签发 RS256 JWT（`iss`, `aud`, `sub=userId`, `tenantId`, `membershipId`, `jti`, `iat`, `exp`），写入 Redis 会话，返回 `LoginResponseEnvelope`（`token`, `tokenType="Bearer"`, `expiresIn`, `refreshToken=null`, `memberships` 含各租户角色列表与 `isDefault`）。
2. **`POST /api/admin/v1/auth/logout`**：
   - 解析并校验 `Authorization: Bearer <token>`（RS256 签名、`iss`/`aud`/`exp`/`jti`），从 Redis 删除会话，返回 `ApiResponseBase`（`code="0"`）。
3. **`GET /api/admin/v1/auth/me`**：
   - 校验 Bearer JWT + Redis 会话活跃 + 数据库实时 `platform_user` 与当前 `tenant_user_membership` 为 `ACTIVE`。
   - 实时查询当前激活成员的有效权限码列表（`user_role -> role(ACTIVE) -> role_permission -> permission`）及所有 `ACTIVE` 成员（结合 `TenantDirectoryClient` 补全 `tenantCode`/`tenantName`/`status` 与角色），返回 `CurrentUserEnvelope`。

---

## 4. 验收门禁与验证策略

1. **单元测试**：覆盖 `AesGcmPrivateKeyCipher`（加解密/篡改检测/AAD 绑定）、`IamSigningKeyService`（无 `FOR UPDATE` 乐观锁轮换与 JWKS 公钥输出）、`RedisAuthSessionStore`（TTL/登出撤销/Redis 异常 fail-closed）、`TenantDirectoryClient`（mTLS/超时/异常 fail-closed）、`AuthV1Controller`（login/logout/me 全分支）与 `Gateway` 使用 IAM 真实 `/.well-known/jwks.json` 验签联调。
2. **Docker 真实集成测试（`scripts/verify_rabbit_mysql_docker.py` 扩展接入 `redis:7-alpine`）**：
   - 迁移 `iam/V4__iam_signing_key.sql`；
   - 真实 MySQL 8.4 + Redis 7 + RS256 密钥生成入库 -> `GET /.well-known/jwks.json` -> `POST /api/admin/v1/auth/login` -> `GET /api/admin/v1/auth/me` -> `POST /internal/iam/v1/membership/verify` 通过 -> `POST /api/admin/v1/auth/logout` -> 再次 `/auth/me` 与 `/membership/verify` 立即 `401` 拒绝；
   - 密钥轮换验证：旧密钥降级 `VERIFY_ONLY` 后，新旧令牌均可被 JWKS 验签，退役 `RETIRED` 后旧令牌立即失效；
   - Redis 故障/停止 fail-closed `503` 验证，以及容器零残留验证。
3. **静态门禁**：`validate_project.py`、OpenAPI/YAML/CSV 校验、6 份冻结文件零变更、零 `FOR UPDATE`、零证书/私钥残留、`git diff --check`。
