# yudao-cloud Adoption

参考仓库：`https://github.com/YunaiV/yudao-cloud`

## 采用策略

| yudao-cloud | ALOP | 策略 |
|---|---|---|
| yudao-dependencies | alop-dependencies | KEEP-CONCEPT |
| yudao-framework | alop-framework | KEEP + REWRITE |
| yudao-gateway | alop-gateway | KEEP-CONCEPT |
| yudao-module-system | alop-iam | REFACTOR |
| yudao-module-infra | alop-infra | REFACTOR |
| yudao-module-bpm | alop-workflow | REFACTOR |
| yudao-module-pay | alop-payment | PROVIDER REFERENCE ONLY |
| yudao-module-crm | alop-crm | UI/COMMON CRM REFERENCE ONLY |
| yudao-ui | alop-admin-web | DROP, REWRITE WITH REACT (11 业务控制台) |
| mall/erp/wms/mes/iot/ai/member/im | - | DROP FROM ALOP CORE |

## 关键架构差异

- ALOP `TenantContext` 仅来自已验签 JWT 与实时认证 Membership，拒绝信任任意客户端 `X-Tenant-Id`。
- ALOP 跨服务一致性默认采用本地事务 + Outbox/Inbox + RabbitMQ + Saga，不用 Seata AT。
- ALOP 全仓业务与 Outbox 均采用乐观锁 CAS / Claim Token 租约，零 `SELECT ... FOR UPDATE`。
- Flowable 仅编排审批流，不作为业务表真相。
- `yudao-pay` 仅参考 Provider 接入模式，Payment 聚合与 HMAC 验签回调由 ALOP 自主实现。
