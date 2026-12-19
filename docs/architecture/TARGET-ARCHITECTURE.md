# Target Architecture

```text
React Admin (alop-admin-web) / UniApp (alop-miniapp)
                        ↓
                 alop-gateway (:48080)
          [本地 RS256 验签 + 防伪头清洗]
          [并行 mTLS: IAM Membership ∥ Tenant ACTIVE]
                        ↓
     Tenant / IAM / Organization / 18 个业务与平台服务
          [DownstreamTenantJwtFilter 覆盖 /api/]
          [@RequirePermission + DataScope 行级过滤]
                        ↓
             MySQL / Redis / RabbitMQ
```

## 服务内四层结构

```text
interfaces      # REST / 内部 mTLS / MQ Consumer / HMAC Webhook
    ↓
application     # Use Case、事务边界、乐观 CAS 协调、Saga
    ↓
domain          # 领域模型、状态机、仓储接口（无 Web/DB 框架依赖）
    ↑
infrastructure  # JDBC、Outbox/Inbox、MQ、加解密、配置装配
```

## 安全与准入边界

- **零信任请求头**：网关与下游统一清洗 `X-User-Id`、`X-Membership-Id`、`X-Alop-*`；`/api/app/v1/**` 与 `/api/admin/v1/**` 均强制经 `DownstreamTenantJwtFilter` 校验 RS256 JWT 与 `X-Tenant-Id` 一致性，禁止从非认证请求头回退租户上下文。
- **精确公开路径**：网关与下游 `public-paths` 禁止通配符（由 `*ApplicationYamlPolicyTest` 回归守护）。
- **外部回调验签**：支付与通知回调统一校验原始报文 `X-Callback-Signature`（HMAC-SHA256 常量时间比对，未配秘钥 fail-closed 返回 `503`，验签失败返回 `403`），不信任请求体中的 `signatureValid` 字段。
- **同租户用户越权隔离**：C 端 `/api/app/v1/**` 涉及客户/收件人归属的接口均按 `actor.userId()` 强制过滤，忽略请求体伪造的 `customerId`。

## 跨服务一致性与并发模型

```text
Business Local TX
├── business rows (乐观锁 version / 条件 CAS，全仓零 SELECT ... FOR UPDATE)
└── outbox (Claim Token 乐观租约抢占)
        ↓
     RabbitMQ
        ↓
Inbox + Consumer Local TX (幂等消费 + 死信/人工任务兜底)
```
