# ALOP Cloud V7.0 统一架构总览

> 规范真源：[`spec/alop-v7.0/00-master/MASTER-SPEC-V7.0.md`](../../spec/alop-v7.0/00-master/MASTER-SPEC-V7.0.md) 与 [`spec/alop-v7.0/01-architecture/architecture-baseline.md`](../../spec/alop-v7.0/01-architecture/architecture-baseline.md)。

---

## 1. 22 微服务与双前端拓扑矩阵

全部后端服务统一基于 **JDK 21 + Spring Boot 3.5.0 + Spring Cloud 2025.0.0 + Spring Cloud Alibaba 2025.0.0.0 + Apache Dubbo 3.3.8 + MyBatis-Plus XML Mapper** 构建（共 **88** 个 Maven 模块、**22** 个可执行 Fat JAR）：

| 服务名 | HTTP/HTTPS 端口 | Dubbo Triple 端口 | 独立数据库（21 库） | Redis Starter | 核心职责与暴露的 `@DubboService`（共 18 个） |
| --- | --- | --- | --- | --- | --- |
| `alop-gateway` | `48080` | — | 无状态 | — | WebFlux 边缘网关、JWT 验签、mTLS 准入、Sentinel 网关流控熔断 |
| `alop-tenant` | `48100` (mTLS) | `20800` | `alop_tenant` | ✅ | 租户生命周期/准入/代维会话（`TenantInternalRpcService`） |
| `alop-iam` | `48101` (mTLS) | `20801` | `alop_iam` | ✅ | 认证、JWKS 轮换、75 项 RBAC（`IamPlatformRpcService`） |
| `alop-organization` | `48102` | `20802` | `alop_organization` | — | 组织树与多部门/兼职行级数据域（`OrganizationDataScopeRpcService`） |
| `alop-infra` | `48103` | `20803` | `alop_infra` | ✅ | 配置字典、高德地理单飞/月配额、微服务治理与 Sentinel 热调审计 |
| `alop-workflow` | `48104` | `20804` | `alop_workflow` | — | 统一审批实例、SoD 双人复核（`WorkflowApprovalRpcService`） |
| `alop-asset` | `48105` | `20805` | `alop_asset` | — | 楼栋空间/房源单元/产权证照/多渠道图库（`AssetReservationVerifyRpcService`） |
| `alop-reservation` | `48106` | `20806` | `alop_reservation` | ✅ | 排期守卫、多单元冲突组乐观抢占（`ReservationCommitRpcService`） |
| `alop-crm` | `48107` | `20807` | `alop_crm` | — | 线索转化、商机流转、带看、报价版本（`CrmInternalRpcService`） |
| `alop-agreement` | `48108` | `20808` | `alop_agreement` | ✅ | 租赁签约/续租竞租/退租交接、预售认购过户（`alop-readiness-agreement`） |
| `alop-billing` | `48109` | `20809` | `alop_billing` | ✅ | 账单计划、租金递增、水电分档/分时计费（`alop-readiness-billing`） |
| `alop-tax` | `48110` | `20810` | `alop_tax` | — | VAT 税率规则与价税分离试算（`alop-readiness-tax`） |
| `alop-payment` | `48111` | `20811` | `alop_payment` | ✅ | 支付单/退款单/提现单、HMAC 回调（`PaymentInternalRpcService` + `alop-readiness-payment`） |
| `alop-finance` | `48112` | `20812` | `alop_finance` | ✅ | 应收 `Receivable`、收款核销、发票/退款额度预占、五层对账（`FinanceInternalRpcService` + `alop-readiness-finance`） |
| `alop-invoice` | `48113` | `20813` | `alop_invoice` | ✅ | 诺诺电子蓝票/红冲、官方 PDF 下载、HMAC 回调（`alop-readiness-invoice`） |
| `alop-ap` | `48114` | `20814` | `alop_ap` | ✅ | 供应商应付、多单批量请款与出款回执核销（`alop-readiness-ap`） |
| `alop-owner-settlement` | `48115` | `20815` | `alop_owner_settlement` | — | 业主托管分成批次计提、审批转 AP 与结清回写（`alop-readiness-owner-settlement`） |
| `alop-notification` | `48116` | `20816` | `alop_notification` | ✅ | 站内信/多通道模板触达与回执防重放 |
| `alop-operations` | `48117` | `20817` | `alop_operations` | — | 报修派单、报价审批、SLA 预警、HR 请假（`OperationsInternalRpcService`） |
| `alop-search` | `48118` | `20818` | `alop_search` + ES 8.15 | — | 招商房源全文检索与『即将可租』角标异步索引 |
| `alop-file` | `48119` | `20819` | `alop_file` + RustFS | — | S3 SigV4 预签名直传、租户存储配额与业务绑定 |
| `alop-integration` | `48120` | `20820` | `alop_integration` | — | 外部连接器凭据、异步导入导出与异常人工介入任务 |

前端工程：
- **管理端（`alop-admin-web`，端口 `5173`）**：React + TypeScript + Ant Design + Vite，16 个按需懒加载业务工作台，统一 `@/` 导入别名与 64 位雪花 ID 字符串精度保护。
- **用户端（`alop-miniapp`，H5 端口 `5174` / 微信小程序 `mp-weixin`）**：UniApp Vue 3 + TypeScript + Vite，主包体 `864 KB / 2,048 KB`。

---

## 2. 安全、服务治理与一致性核心架构

### 2.1 零信任租户鉴权与强 Token 内部区
- **外部流量（`/api/**`）**：网关完成 JWT 验签与 `alop-iam` / `alop-tenant` mTLS 准入校验；下游服务由 `DownstreamTenantJwtFilter` 独立复验 Bearer JWT 构建 `TenantContext`，严禁回退信任客户端 `X-Tenant-Id` / `X-User-Id`。C 端 `/api/app/v1/**` 强制以 `actor.userId()` 隔离归属（防 IDOR）。
- **内部流量（Dubbo 3 Triple + `/internal/**`）**：
  - 全部同步跨服务调用统一收口至 **Dubbo 3 Triple (`tri`, HTTP/2) + Nacos (`namespace=alop`)**（共 11 个 RPC 接口、18 个 `@DubboService` 提供端），保留 `alop.rpc.enabled=false` HTTP `/internal/**` 双模回退；
  - `AlopDubboConsumerAuthFilter` / `AlopDubboProviderAuthFilter` 与 `InternalZoneGuardFilter` 强制常量时间校验 ≥32 字符 `ALOP_INTERNAL_AUTH_TOKEN` 及正整数租户标识（平台级跨租户方法显式白名单豁免租户头但照常强制校验 Token），并在入站后立即剥离秘钥头；
  - 内部失败语义严格二分：仅未命中返回空，`401/403` 抛 `INTERNAL_AUTH_FAILED`，网络/熔断异常抛 `DEPENDENCY_UNAVAILABLE`（资金状态查询恒映射 `UNKNOWN`）。
- **三方 Webhook 回调（支付 / 通知 / 诺诺电票）**：全部强制校验原始报文 HMAC-SHA256 `X-Callback-Signature`、`X-Callback-Timestamp` 时间窗与 `RedisCallbackReplayGuard` `X-Callback-Nonce` 分布式防重放（遇可重试 `503` 自动释放 Nonce，支持 `X-Callback-Key-Id` 双秘钥轮换）。

### 2.2 全仓零悲观锁并发模型与 Redis 单调 `fence_token`
- **零悲观锁**：全仓 SQL `0` 处 `SELECT ... FOR UPDATE` / `LOCK IN SHARE MODE`。所有状态流转采用乐观 `version` CAS、事务首句父行/守护行（如 `resource_schedule_guard`、`membership_dept_guard`、`resource_listing_profile`）原子递增（规避 MySQL RR 首次 `SELECT` 提前固定 MVCC ReadView 与子表 `DELETE + INSERT` 间隙锁死锁），多行批量写入统一按业务主键升序加锁。
- **单调递增 `fence_token` 分布式锁（Kleppmann Fencing Token）**：
  - `alop-spring-boot-starter-lock` 与 `alop-spring-boot-starter-redis` 在每次获锁时由单往返原子 Lua 脚本递增同 CRC16 槽位的持久化序列键 `<prefix>fence:{<fullLockKey>}`（附 24h 滑动 TTL，零 `CROSSSLOT`、零内存泄漏），签发严格递增的 `LockLease.fenceToken()`（`1, 2, 3, ...`）；
  - 锁值采用 `<fenceToken>:<ownerToken>` 编码（兼容 `ip:port` 冒号标识），释放与续期同时比对 `ownerToken` 与 `fenceToken`，杜绝同实例跨超时重入误释放；
  - `FencingTokenTracker` 与 `DistributedLockClient.runIfAcquiredFenced` 内置高水位预检及 `isFenceCurrent` 中段续检，全仓 **10/10** 多副本定时任务全部接入，并通过 Micrometer 暴露 `alop_distributed_lock_acquisitions_total` 与 `alop_distributed_lock_fence_rejections_total` 联动 Prometheus 告警。

### 2.3 Durable Saga、Outbox/Inbox 与 `UNKNOWN` 资金红线
- **领域解耦**：严格分离 `Bill`（计费域）与 `Receivable`（财务域），Payment 绝不直接修改 `Bill` 状态；跨服务事件全部经本地同事务 `mq_outbox`（由 `AlopTransactionFactory` 强制保障显式 `openSession(false)` 的真实本地 JDBC 事务边界）投递 RabbitMQ，消费端经 `mq_inbox` 幂等去重。
- **21/21 服务 Durable Saga**：基于 `alop-spring-boot-starter-saga` 实现带 `claim_token` 围栏写校验的持久化编排与过期租约自动接管；凡资金/税控外部调用返回 `UNKNOWN`（或 Dubbo `retries=0` 超时/Sentinel 熔断），一律立即进入 `MANUAL_INTERVENTION` 停车并联动 `alop-finance` 五层对账中心与合同关单门禁，严禁盲目重试。
