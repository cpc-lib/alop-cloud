# ALOP Cloud（房源租赁售卖系统）架构 / 业务 / 安全审计问题清单

> **审计日期**：2026-12-19  
> **审计视角**：高级架构师 × 高级业务分析师 × 高级安全/合规审计  
> **审计方法**：基于当前工作区真实源码、配置文件、DDL 与 K8s/Compose 清单逐项核验（不含臆测项；**所有问题均附实际文件路径与行号证据**）。  
> **结论**：当前系统已具备可运行的多租户微服务骨架、OpenAPI 契约对齐与核心单域逻辑，但距离**真实商业上线（尤其涉及资金、多副本部署与房源售卖业务）**仍存在多项 P0/P1 阻断级缺陷，整体状态维持 **`PRODUCTION: NOT READY`**。

## 汇总概览

| 级别 | 数量 | 核心主题 |
|---|---:|---|
| **P0（阻断上线 / 资损与越权）** | 6（3 已闭环、3 部分闭环） | 伪造支付回调（已闭环）、回调漏校金额币种+人工稽核单（已闭环）、C 端预约权威校验（已闭环）、行级 DataScope 接线（部分闭环：已覆盖 `alop-organization` 与 `Asset`/`CRM`/`Agreement`/`Invoice`/`Integration` 具备归属列的查询）、K8s 清单可启动性（部分闭环：已补齐 HTTP 探针、RMQ/Redis 凭据与 TLS 开关及全 21/21 业务服务 `StatefulSet`）、跨服务业务事件驱动（部分闭环：核心业财三跳 + `alop-notification` + `* -> alop-search` 全链路生产者/消费者已接线，仅待 Docker 容器端到端复验） |
| **P1（严重架构与业务缺陷）** | 9（2 已闭环、7 部分闭环、0 待处理） | **`ISSUE-007` 已闭环**（21/21 `StatefulSet` `WORKER_ID`）、**`ISSUE-008` 已闭环**（支持会话与 `alop-search` 持久化）；`ISSUE-009`（方式 1 售卖/一手预售全链路已落盘，仅待真实政务/银行 SDK 与 Docker IT）、`ISSUE-010`（代码侧 Job 已全部落盘：预约过期、支付/退款/发票/红冲/出款/网签/按揭 `UNKNOWN` 核销、租户到期、应收逾期与周期账单生成）、`ISSUE-011`、`ISSUE-012`、`ISSUE-013`（**8/8** 核心域探针 + 退租售卖拦截）、`ISSUE-014`、**`ISSUE-015`（代码/REST 接线/K8s `secretKeyRef` 编排层已闭环，仅待部署注入真实商户凭据与沙箱/真机联调）** |
| **P2（可观测性、合规与工程治理）** | 7（2 已闭环、5 部分闭环、0 待处理） | 连接池 `autoCommit` 恢复（`ISSUE-020` 已闭环）、Gateway 弃用配置键迁移（`ISSUE-021` 已闭环）；`ISSUE-016`（代码侧指标已收口：22/22 服务 Actuator/Prometheus + 5/5 中继服务 `alop.outbox.backlog` + `UNKNOWN` 存量 Gauge，仅待 Docker/K8s 实机抓取）、`ISSUE-017`（代码侧审计与 WORM 归档适配器已收口：10 大高敏感域 + 7–10 年留存策略 + 只读 SHA-256 JSONL 归档导出器 + 纯 JDK AWS SigV4 Object Lock `COMPLIANCE` 上传器，仅待真实 Object Lock 桶凭据与定时调度）、`ISSUE-018`（Gateway 安全头 + 非通配符 CORS + Redis Lua 分布式限流 K8s 接线 + 可选 `HttpOnly; SameSite=Strict` 会话 Cookie/双提交 CSRF + `CaptchaVerificationPort` 登录验证码校验接线 + 纯 JDK RFC 6238 `TotpVerifier`，待真实验证码凭据、MFA 绑定流程与生产 Redis 实机联调）、`ISSUE-019`（代码侧加固已收口：密码复杂度 + 历史防复用 + 最大有效期/强制改密 + Redis 失败锁定 + 单次轮换 Refresh Token + 受审计密钥轮换/退役 API + `KeyEncryptionPort` KMS 信封加密 SPI，仅待真实 KMS/HSM 托管）、`ISSUE-022`（根目录 `README.md` 已同步，待基线脏文件归档与冻结矩阵缺口） |

---

## P0 — 阻断上线（资损 / 越权 / 运行断裂）

### ISSUE-001 `[安全/审计][资金]` 管理端支付回调接口仍信任调用方传入的 `signatureValid` 与 `bodyHash` — **✅ 已修复**
- **修复记录（2026-12-19）**：`PaymentV1Controller` 的 `POST /api/admin/v1/payments/callback` 已无条件拒绝并返回 `403 ADMIN_CALLBACK_DISABLED`，不再透传调用方 `signatureValid`/`bodyHash`；所有支付结果入账须经 `PaymentCallbackV1Controller` 原始报文 HMAC-SHA256 验签。已由 `PaymentV1ControllerTest` 覆盖验证。
- **证据**：
  - [PaymentV1Controller.java](backend/alop-payment/alop-payment-server/src/main/java/com/company/alop/payment/interfaces/rest/PaymentV1Controller.java#L44-L61)（`POST /api/admin/v1/payments/callback`）
  - [PaymentService.java](backend/alop-payment/alop-payment-server/src/main/java/com/company/alop/payment/application/service/PaymentService.java#L86-L99)
- **问题**：虽然公开回调 `PaymentCallbackV1Controller` 已改为强制 HMAC-SHA256 原始报文验签，但 `PaymentV1Controller` 仍暴露了 `POST /api/admin/v1/payments/callback`，且直接把请求体中的 `req.signatureValid()` 与 `req.bodyHash()` 透传给 `PaymentService.processCallback`。任意持有 `payment:query-provider` 权限的内部人员或被盗用账号均可构造 `"signatureValid": true` 伪造支付成功。
- **风险**：内部欺诈、直接制造虚假收款/资金账实不符，严重违反审计职责分离（SoD）。
- **修复建议**：下线 `POST /api/admin/v1/payments/callback`，或将其改为只允许触发“主动向渠道查单核验（`provider-query`）”而不接收外部 `signatureValid` 布尔值；确保所有支付结果入账仅来自经密码学验签的回调或渠道查单适配器。

### ISSUE-002 `[业务][资金][安全]` 支付/退款回调未校验实付金额与币种是否匹配原订单 — **✅ 已修复**
- **修复记录（2026-12-19）**：`PaymentLifecycleService`（`handlePaymentCallback` / `handleRefundCallback`）与 `PaymentService` 均已改为读取 `payment_order.{amount,currency}` / `refund_order.refund_amount`，强制校验金额与币种严格一致（新增 `409 PAYMENT_CURRENCY_MISMATCH`，失配记录 `REJECTED_AMOUNT_MISMATCH` / `REJECTED_CURRENCY_MISMATCH` 并向 `integration_task` 写入 `PAYMENT_CALLBACK_MISMATCH` 人工稽核单，`manual_required=1`）；同步修复 `ISSUE-020`。已由 `PaymentLifecycleServiceTest`（验证 3 条稽核任务）、`PaymentServiceTest` 覆盖。注：待 Docker 启动后复验真实 MySQL IT。
- **证据**：
  - [PaymentLifecycleService.java](backend/alop-payment/alop-payment-server/src/main/java/com/company/alop/payment/application/service/PaymentLifecycleService.java#L437-L486)（`handlePaymentCallback`）
  - [PaymentLifecycleService.java](backend/alop-payment/alop-payment-server/src/main/java/com/company/alop/payment/application/service/PaymentLifecycleService.java#L496-L525)（`handleRefundCallback`）
  - [PaymentService.java](backend/alop-payment/alop-payment-server/src/main/java/com/company/alop/payment/application/service/PaymentService.java#L94-L129)
- **问题**：`handlePaymentCallback` 仅 `SELECT id, tenant_id, status, version FROM payment_order WHERE payment_no = ?`，未读取 `amount` 与 `currency`，直接把回调传入的 `amount` 写入 `payment_transaction` 并将 `payment_order` 置为 `SUCCEEDED`；`handleRefundCallback` 存在同类问题。
- **风险**：即使签名合法（例如异常渠道报文、金额篡改或单位分/元换算错误），`0.01 CNY` 或 `100 USD` 也能结清 `100,000 CNY` 租金/押金订单，造成重大资损。
- **修复建议**：查询 `payment_order.amount`/`currency` 与 `refund_order.refund_amount`，强制执行 `order.amount.compareTo(callbackAmount) == 0` 且币种严格一致；不一致时记录异常回调日志、触发告警与人工稽核任务（`integration_task`），严禁推进订单为 `SUCCEEDED`。

### ISSUE-003 `[业务][安全]` C 端预约接口信任客户端传入的 `quotedPrice`、`holdMinutes` 与 `conflictPeerResourceIds` — **✅ 已修复**
- **修复记录（2026-12-19）**：
  1. `AppReservationV1Controller` 强制 `holdMinutes` 默认 `30` / 硬上限 `1..1440`，校验 `resourceUnitId`/`offeringId`/时间窗，剥离客户端 `quotedPrice` 与 `conflictPeerResourceIds`，单号改为 `RES-<16位UUID>`。
  2. `alop-asset` 新增 `JdbcAssetRepository.findOffering`、`AssetHierarchyService.verifyReservationItems` 与内部接口 `AssetInternalController`（`POST /internal/asset/v1/reservations/verify`，恒定时间 `X-Internal-Token` fail-closed 鉴权），实时校验 `resource_unit` 可租状态、活跃冲突组 peers、重叠装修期及生效 `offering` 价格/有效期/租期上下限。
  3. `alop-reservation` 新增 `AssetVerificationClient`（JDK `HttpClient`，1s/2s 超时、零重试、未配置或不可用 fail-closed `503`），将 `alop-asset` 返回的权威价格与冲突组 peers 注入 `ReservationService.createReservation` 参与 `resource_schedule_guard` 乐观 CAS 防重。K8s 清单已最小权限挂载 `ALOP_INTERNAL_AUTH_TOKEN` 与 `ALOP_ASSET_BASE_URL`。
  4. 已由 `AssetInternalControllerTest` 与 `AppReservationV1ControllerTest` 覆盖验证（含 `resource_schedule_guard.schedule_version = 1` 冲突对等方校验及 `503` fail-closed）。
- **剩余边界**：按 `quotationVersionId` 锁价核验（`alop-crm`）及内部接口 mTLS 双向认证隔离（见 `ISSUE-011`）可按上线阶段增强；待 Docker 启动后复验真实跨容器联调。
- **证据**：
  - [AppReservationV1Controller.java](backend/alop-reservation/alop-reservation-server/src/main/java/com/company/alop/reservation/interfaces/rest/AppReservationV1Controller.java#L37-L56)
  - [ReservationService.java](backend/alop-reservation/alop-reservation-server/src/main/java/com/company/alop/reservation/application/service/ReservationService.java#L112-L113)、[L149-L150](backend/alop-reservation/alop-reservation-server/src/main/java/com/company/alop/reservation/application/service/ReservationService.java#L149-L150)、[L184](backend/alop-reservation/alop-reservation-server/src/main/java/com/company/alop/reservation/application/service/ReservationService.java#L184)
- **问题**：
  1. `conflictPeerResourceIds` 由 C 端客户端提交；恶意用户传 `[]` 即可绕过整租/分租（`WHOLE_VS_ROOM`）互斥冲突检查，造成**一房多锁/超卖**。
  2. `quotedPrice` 直接采信客户端报文（为空甚至落 `0`），未从报价单/房源发布价权威校验。
  3. `holdMinutes` 无上限校验（仅 `Math.max(1, req.holdMinutes())`），恶意用户可传入超大值恶意锁死房源档期数年。
  4. 未向 `alop-asset` 校验目标房源是否处于 `ACTIVE` 可租状态或与装修期（`renovation_order`）冲突。
- **风险**：恶性锁房占库存（拒绝服务）、整分租双租纠纷、低价锁单。
- **修复建议**：预约创建时由服务端按 `quotationVersionId` / `offeringId` 权威回填价格与最长锁定时长（如默认 30 分钟、硬上限 1440 分钟）；由 `alop-reservation` 经内部受信任接口/同步校验从 `alop-asset` 拉取冲突组 peers、资源状态及装修期窗口。

### ISSUE-004 `[安全/审计][多租户]` 行级 `DataScope`（5 种策略）在业务查询中完全未生效 — **⚠️ 部分修复（已覆盖 5 个具备归属列的业务域查询）**
- **修复记录（2026-12-19）**：
  1. `alop-spring-boot-starter-datascope` 新增微服务安全的 `DataScopeSqlBuilder.buildScopedPredicate(...)`、`DataScopeTargetResolver` 接口与 `HttpOrganizationDataScopeResolver`（JDK `HttpClient`，500ms/1s 超时、零重试、失败返回空集合 fail-closed `1=0`），并在 `AlopDataScopeAutoConfiguration` 自动装配。
  2. `alop-organization` 新增 `JdbcOrganizationRepository.findSubtreeOrgIds` / `findActiveTeamIdsForMembership`、`OrganizationDataScopeService.resolveScopeTargets` 与内部接口 `OrganizationInternalController`（`POST /internal/organization/v1/data-scope/resolve`，恒定时间 `X-Internal-Token` fail-closed 鉴权）。
  3. `AssetServiceConfiguration` 与 `CrmServiceConfiguration` 已将 `DataScopeTargetResolver` 分别注入 `JdbcAssetRepository.findAsset`（`management_team_id` / `created_by`）与 `CrmCustomerService.findCustomer`（`owner_team_id` / `owner_user_id`）；K8s 清单已最小权限挂载 `ALOP_INTERNAL_AUTH_TOKEN` 与 `ALOP_ORGANIZATION_BASE_URL`。
  4. 新增接入 `IntegrationTaskService`（`listTasks`、`findTask`，按 `owner_user_id` 过滤）、`InvoiceService`（`findInvoiceStatus`、`createEmailDelivery`，按 `created_by` 过滤）与 `AgreementExtensionsService`（`queryParties`、`listResourceTransfers`，按 `created_by` 过滤）；无 `org_id`/`team_id` 列的表对 `ORG_*`/`TEAM` 自动 fail-closed `1=0`。
  5. 已由 `DataScopeSqlBuilderTest`、`OrganizationInternalControllerTest`、`AssetInternalControllerTest`、`CrmCustomerServiceTest`、`IntegrationTaskServiceTest`、`InvoiceServiceTest`、`AgreementExtensionsServiceTest` 覆盖验证（含 `SELF` 正负向隔离、`TEAM` fail-closed 与 `ALL` 放行）。
- **剩余缺口**：核验确认 `alop-asset`（`JdbcAssetRepository.java:97`）与 `alop-crm`（`CrmCustomerService.java:137`）除已接线的 `findAsset`/`findCustomer` 外无其他 `FROM asset|customer|crm_lead|opportunity` 查询；冻结 V1 DDL 多数表不含 `org_id`/`team_id` 列（如 `agreement`、`bill`、`payment_order`、`receivable`、`invoice`、`integration_task`、`agreement_party`、`resource_transfer`），故 `ORG_ONLY`/`ORG_AND_SUB`/`TEAM` 在缺列域仍 fail-closed `1=0`（需后续 Schema 演进补齐归属列并下发）；生产建议将内部 Token 升级为 mTLS（见 `ISSUE-011`）。
- **证据**：
  - [PermissionDataScopeInterceptor.java](backend/alop-framework/alop-spring-boot-starter-datascope/src/main/java/com/company/alop/framework/datascope/PermissionDataScopeInterceptor.java#L63-L66)
  - [AlopDataScopeAutoConfiguration.java](backend/alop-framework/alop-spring-boot-starter-datascope/src/main/java/com/company/alop/framework/datascope/AlopDataScopeAutoConfiguration.java#L28)
  - 全仓 `backend/**/src/main` 扫描 `DataScopeSqlBuilder` / `DataScopeContextHolder`：除 `datascope` starter 自身外，业务服务与仓储调用次数为 **0**。
- **问题**：`@RequirePermission` 确实在 `/api/admin/**` 被拦截器校验，且拦截器设置了 `DataScopeContextHolder`，但**没有任何业务 Service/Repository 调用 `DataScopeSqlBuilder` 或读取 `DataScopeContextHolder`**。此外，`AlopDataScopeAutoConfiguration` 仅挂载到 `/api/admin/**`（未覆盖潜在其他受保护路径）。
- **风险**：同租户内只要具备 `crm:customer:view`、`agreement:view`、`asset:view` 等菜单权限，任何员工即可越权查看全公司所有部门、项目与业务员的客户隐私与合同金额，无法满足大中型物业/集团多门店权限隔离要求。
- **修复建议**：在所有带 `@DataScope` 的核心列表/详情/导出 SQL 中接入 `DataScopeSqlBuilder` 与 `alop-organization` 组织树/管理团队/ResourceACL 范围条件，并补充同租户跨组织、跨团队、跨负责人的负向回归测试。

### ISSUE-005 `[运维/部署][架构]` K8s 清单缺少核心运行配置，无法直接在真实集群启动 — **⚠️ 部分修复（清单已就绪，待真实集群 `kubectl apply` 与证书注入）**
- **修复记录（2026-12-19）**：已补齐 `configmap-common.yaml`（禁用 Nacos discovery、配置 RabbitMQ/Redis Host/Port 及 `SPRING_RABBITMQ_SSL_ENABLED`/`SPRING_DATA_REDIS_SSL_ENABLED` TLS 开关）、`secrets.example.yaml`（新增 `ALOP_MTLS_STORE_PASSWORD`、`SPRING_RABBITMQ_USERNAME`、`SPRING_RABBITMQ_PASSWORD`、`SPRING_DATA_REDIS_PASSWORD` 占位）及 `services.yaml`（全部 **21/21** 业务服务均已补齐 `SPRING_DATASOURCE_URL`、挂载 `alop-mtls-certs` 只读 Secret 与 `SPRING_APPLICATION_JSON` SSL Bundle；8 个 RabbitMQ 服务挂载 MQ 凭据、`alop-iam` 挂载 Redis 密码；全 21 服务切换为 HTTP `/actuator/health/{readiness,liveness}` 探针（隔离端口 `48090`、`ssl.enabled: false`）并添加 `prometheus.io/*` 注解；全部 **21/21** 业务服务均已改为 `StatefulSet` 按 Pod ordinal 派生唯一 `WORKER_ID`；启用 `ALOP_OUTBOX_RELAY_ENABLED=true`、`ALOP_FINANCE_CONSUMER_ENABLED=true`、`ALOP_NOTIFICATION_CONSUMER_ENABLED=true` 与 `ALOP_SEARCH_CONSUMER_ENABLED=true`）。已通过 PyYAML 结构校验（42 文档：`StatefulSet: 21`、`Service: 21`、`httpGet readiness/liveness: 21/21`）。
- **剩余缺口**：未在真实 K8s 集群执行 `kubectl apply`、TLS 开关启用与秘钥/CA 证书注入验证。
- **证据**：
  - [services.yaml](deployment/k8s/services.yaml)（全 21 个 Deployment，均设 `replicas: 2`）
  - [configmap-common.yaml](deployment/k8s/configmap-common.yaml)
- **问题**：扫描 `deployment/k8s/services.yaml` 发现完全缺失以下必需配置项（命中 **0** 处）：
  - `SPRING_DATASOURCE_URL`（20 个 DB 服务无法确定目标库地址）
  - `SPRING_RABBITMQ_HOST` / `SPRING_DATA_REDIS_HOST`（IAM 会话与 Outbox/MQ 无法连接）
  - `ALOP_TENANT_WORKER_ID` / `ALOP_IAM_WORKER_ID`（`alop-tenant`、`alop-iam` 必填环境变量，缺失直接启动失败，且多副本不能共享同一固定 workerId）
  - `ALOP_IAM_SERVER_SSL_BUNDLE`、`ALOP_TENANT_SERVER_SSL_BUNDLE` 及客户端 mTLS KeyStore/TrustStore Secret Volume 挂载
  - 仅使用 `tcpSocket` 探针，无真实 HTTP `/readyz` / `/livez` 依赖就绪探针。
- **风险**：`kubectl apply -f deployment/k8s/` 会大面积 `CrashLoopBackOff`，无法按预期部署。
- **修复建议**：补齐每服务的独立 `ConfigMap`/环境变量（库 URL、Rabbit/Redis、mTLS 证书 Secret 挂载、基于 StatefulSet ordinal 或协调器分配的唯一 `worker-id`），并接入 Spring Boot Actuator 健康检查探针。

### ISSUE-006 `[架构][业务]` 核心业务域跨服务 Outbox/MQ 事件链尚未贯通 — **⚠️ 部分修复（已打通核心业财三跳）**
- **修复记录（2026-12-19）**：
  1. **通用底座**：新增无锁 Claim-Token `OutboxRelay`（`alop-spring-boot-starter-outbox`，零 `FOR UPDATE`，支持重试退避与 `DEAD` + `integration_task`）；`InternalEventContext` 白名单已纳入 `alop-agreement`、`alop-billing`、`alop-payment`、`alop-finance`。
  2. **`Payment -> Finance`**：`PaymentLifecycleService` 事务内写入 `payment.payment.succeeded.v1` Outbox + `PaymentOutboxRelayConfiguration`；`alop-finance` 新增幂等 `mq_inbox` 消费者 `PaymentSucceededConsumer`（写入 `collection_record`）。
  3. **`Agreement -> Billing`**：`AgreementLifecycleService.sign(...)` 事务内写入完整 `agreement.agreement.signed.v1`（含 `agreement_item`）至 `mq_outbox` + `AgreementOutboxRelayConfiguration`；`alop-billing` 新增幂等 `mq_inbox` 消费者 `AgreementSignedConsumer`（生成首笔 `DRAFT` 账单及 `bill_item`）。
  4. **`Billing -> Finance`**：`BillingService.issueBill(...)` 事务内写入完整 `billing.bill.issued.v1` 至 `mq_outbox` + `BillingOutboxRelayConfiguration`；`alop-finance` 新增幂等 `mq_inbox` 消费者 `BillIssuedConsumer`（写入 `OPEN` 应收 `receivable`，受 `uk_recv_bill_charge` 保护），统一共享 `SnowflakeIdGenerator` Bean 与可配置 exchange。
  5. **事件契约补齐**：`PaymentLifecycleService.insertAttempt` 改为在创建尝试时绑定当前生效的 `tenant_payment_merchant.id`（并保留 `merchant_config_id=0` 旧数据按 `(tenant_id, channel)` 回查兜底）；`enqueuePaymentSucceeded` 已补齐 `payment-succeeded-v1.schema.json` 全部必填字段（`attemptId`、`attemptNo`、`paymentMethod`、`providerMerchantId`、`providerAppId`、`businessRelations`）。
  6. **`* -> Notification` 幂等消费链**：`InternalEventContext` 白名单已纳入 `alop-notification`；`NotificationDispatchService` 新增事务连接重载 `enqueueIdempotent(Connection, ...)`；`alop-notification` 新增 `BusinessEventNotificationConsumer` 与 `NotificationMessagingConfiguration`，订阅 `agreement.agreement.signed.v1`、`billing.bill.issued.v1`、`payment.payment.succeeded.v1` 三条冻结注册表事件并在同事务内经 `mq_inbox` + `uk_notification_message_dedup` 幂等写入 `notification_message`（K8s 已启用 `ALOP_NOTIFICATION_CONSUMER_ENABLED=true` 并挂载 RabbitMQ 凭据）。
  7. **`* -> Search` 全链路（生产者 Outbox + 中继 + 幂等消费投影）**：
     - **消费侧**：`InternalEventContext` 白名单已纳入 `alop-search`；`alop-search` 新增 `SearchDocumentRepository`、`JdbcSearchDocumentRepository`（`alop_search.search_document`，无锁 INSERT + 单调 `source_version` CAS + `LIKE` 通配符转义与 `LIMIT 200`）、`SearchProjectionConsumer` 与 `SearchMessagingConfiguration`，订阅冻结注册表全部 3 条事件。
     - **生产侧**：`AgreementLifecycleService.close(...)` 事务内写入 `agreement.agreement.closed.v1`（复用 `AgreementOutboxRelayConfiguration`）；`alop-finance` 新增 `CollectionCreatedEventPublisher` 与 `FinanceOutboxRelayConfiguration`，在 `PaymentSucceededConsumer`、`FinanceAllocationService.createCollection`、`FinanceEnterpriseService.claimUnidentifiedCollection` 三条 `collection_record` 写入路径同事务入队 `finance.collection.created.v1`；`alop-asset` 纳入 `InternalEventContext` 白名单，新增 `JdbcAssetRepository.markResourceUnitSold`、`AssetHierarchyService.markResourceSold` 与 `AssetOutboxRelayConfiguration`，在将 `sellable` 房源 CAS 置为 `SOLD` 时同事务入队 `asset.resource.sold.v1`。
  8. **K8s、Compose 与单测**：`services.yaml` 已对 `alop-agreement`/`alop-billing`/`alop-payment`/`alop-finance`/`alop-asset` 启用 `ALOP_OUTBOX_RELAY_ENABLED=true`、对 `alop-billing`/`alop-finance`/`alop-notification`/`alop-search` 启用对应 Consumer 开关（`docker-compose.full.yml` 同步更新）；已由 `OutboxRelayTest`、`AgreementLifecycleServiceTest`、`AgreementSignedConsumerTest`、`BillingServiceTest`、`BillIssuedConsumerTest`、`PaymentLifecycleServiceTest`、`PaymentSucceededConsumerTest`、`BusinessEventNotificationConsumerTest`、`AssetHierarchyServiceTest`、`SearchProjectionConsumerTest` 覆盖验证。
- **剩余缺口**：当前 Docker 守护进程未启动，尚未完成真实容器端到端与 `verify_rabbit_mysql_docker.py` 复验；`alop-asset` 的 `markResourceSold` 对外售卖流程入口与 REST 契约仍待随 `ISSUE-009`（售卖域闭环）统一设计。
- **证据**：
  - 全仓 `backend/**/src/main` 扫描 `@RabbitListener` 仅命中 **2 处**（均为租户开通 Saga）：
    - [alop-iam TenantProvisioningConsumer.java](backend/alop-iam/alop-iam-server/src/main/java/com/company/alop/iam/interfaces/mq/TenantProvisioningConsumer.java#L35)
    - [alop-tenant TenantProvisioningConsumer.java](backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/interfaces/mq/TenantProvisioningConsumer.java#L45)
  - `AgreementLifecycleService`、`BillingService`、`PaymentLifecycleService` 扫描 `mq_outbox` / `JdbcOutboxStore` 命中 **0 处**。
  - `alop-spring-boot-starter-outbox` 仅含 `JdbcOutboxStore` / `OutboxEvent`，无统一后台轮询投递器（Outbox Relay）。
- **问题**：跨服务业务闭环（如 `BusinessClosureSagaIT`）目前依赖测试代码编排串联；真实运行态下，**合同签署不会自动驱动 Billing 出账，支付成功不会自动投递 `PaymentSucceeded` 给 Finance 入收款待核销，资源/合同变更也不会自动同步 `alop-search` 与发送 `alop-notification`**。
- **风险**：各域数据在真实生产运行时处于“孤岛状态”，必须靠人工补单，无法形成自动化业财闭环。
- **修复建议**：优先打通 `Payment -> Finance`、`Agreement -> Billing`、`Billing -> Finance` 及 `* -> Notification/Search` 的 `JdbcOutboxStore.enqueue` + 通用 Outbox Relay 后台调度 + 各域 `@RabbitListener` 幂等 `mq_inbox` 消费链路。

---

## P1 — 严重架构、多副本与业务缺陷

### ISSUE-007 `[架构][数据一致性]` 25 处生产代码使用 `AtomicLong(System.currentTimeMillis() * 1000L)` 生成主键 ID — **✅ 已修复**
- **修复记录（2026-12-19）**：
  1. 已清除 `src/main` 全部 26 处 `new AtomicLong(System.currentTimeMillis() * 1000L)` 以及 `AppReservationV1Controller` 的 `RES-<ms>`、`AppWorkOrderV1Controller` 的 `WO-<ms>`，统一替换为 `SnowflakeIdGenerator` 与 `UUID` 16 位十六进制随机单号（全仓扫描 `ZERO_TIMESTAMP_ID_GENS`）。
  2. 全部 **21/21** 业务服务均已通过 `@Value("${alop.<svc>.worker-id:...}")` 注入共享 `SnowflakeIdGenerator` Bean，并顺带修复 `AppCrmV1Controller`、`FinanceServiceConfiguration`（移除 `FinanceMessagingConfiguration` 重复 Bean）与 `IamAuthConfiguration.tenantRbacService` 绕过配置使用静态 `DEFAULT_IDS` 的问题；`services.yaml` 全部 21 个业务服务均为 `StatefulSet` 并按 Pod ordinal 派生唯一 `WORKER_ID`。
  3. 运维边界：单服务 `StatefulSet` ordinal 上限依赖 `SnowflakeIdGenerator.MAX_WORKER_ID = 1023L`，时钟单调性仍依赖集群 NTP 同步。
- **证据**：全仓扫描命中 **25 处**，涉及 `Agreement`、`Ap`、`Asset`、`Billing`、`Crm`、`File`、`Finance`、`Iam`（`TenantRbacService`）、`Infra`、`Integration`、`Invoice`、`Notification`、`Operations` 等几乎全部业务服务；另见 [AppReservationV1Controller.java](backend/alop-reservation/alop-reservation-server/src/main/java/com/company/alop/reservation/interfaces/rest/AppReservationV1Controller.java#L53)（`"RES-" + System.currentTimeMillis()`）与 [AppWorkOrderV1Controller.java](backend/alop-operations/alop-operations-server/src/main/java/com/company/alop/operations/interfaces/rest/AppWorkOrderV1Controller.java#L55)（`"WO-" + System.currentTimeMillis()`）。
- **问题**：在 K8s `replicas: 2`、同一毫秒并发请求、容器重启或 NTP 时钟回拨时，极易生成重复主键 ID 或重复业务单号。
- **修复建议**：全仓统一注入已有的 `SnowflakeIdGenerator`（或数据库号段/UUIDv7 业务单号），并通过集中分配的 `workerId` 确保跨 Pod 唯一；业务单号增加唯一约束与随机后缀/序列号。

### ISSUE-008 `[架构][多副本]` `alop-search` 与 `PlatformSupportSessionController` 使用进程内存 `ConcurrentHashMap` 存储状态 — **✅ 已修复**
- **修复记录（2026-12-19）**：
  1. **支持会话持久化**：核对冻结 DDL 后确认 `support_session` 表归属 `alop_tenant`。`alop-tenant` 新增 `JdbcSupportSessionRepository`（零 `FOR UPDATE`、条件 CAS 撤销）与内部接口 `SupportSessionInternalController`（`POST /internal/tenant/v1/support-sessions` 及 `/{sessionId}/revoke`，mTLS + 恒定时间 `X-Internal-Token` fail-closed）；`alop-iam` 新增 `SupportSessionStore` + `HttpTenantSupportSessionStore`，彻底移除 `PlatformSupportSessionController` 中的 `ConcurrentHashMap` 并补齐 `POST /api/platform/v1/support-sessions/{sessionId}/revoke`。
  2. **搜索投影持久化**：`alop-search` 新增纯领域接口 `SearchDocumentRepository` 与无锁 `JdbcSearchDocumentRepository`（落盘 `alop_search.search_document`，已纳入 `scripts/generate_full_init_sql.py` 的 5 个辅助库），彻底移除 `TenantSearchIndexService` 中的 `ConcurrentHashMap`；`services.yaml` 已将 `alop-search` 升级为 `StatefulSet` 并挂载 `SPRING_DATASOURCE_URL` 与 RabbitMQ 凭据；已由 `TenantSearchIndexServiceTest` 与 `SearchProjectionConsumerTest` 覆盖验证。
  3. **运维边界**：联调前需确认 `alop-iam` 的 `/api/platform/v1/support-sessions/{sessionId}/revoke` 与 `DownstreamTenantJwtFilter` 精确路径 `public-paths` 规则匹配；大数据量全文检索阶段可平滑将 `SearchDocumentRepository` 适配器切换为 Elasticsearch/OpenSearch。
- **证据**：
  - [TenantSearchIndexService.java](backend/alop-search/alop-search-server/src/main/java/com/company/alop/search/application/service/TenantSearchIndexService.java#L15)
  - [PlatformSupportSessionController.java](backend/alop-iam/alop-iam-server/src/main/java/com/company/alop/iam/interfaces/rest/PlatformSupportSessionController.java#L31)
- **问题**：Pod 重启即全量丢失索引与平台支持会话；在 `replicas: 2` 下不同请求命中不同 Pod 会出现搜索结果不一致、支持会话查不到/无法撤销的脑裂问题。
- **修复建议**：`alop-search` 接入 Elasticsearch/OpenSearch（或暂时改为 MySQL 只读投影索引）；`PlatformSupportSessionController` 持久化到 `alop_iam` 的 `support_session` 表及 Redis 撤销表，并补齐过期/吊销与审计记录。

### ISSUE-009 `[业务]` 名为“房源租赁售卖系统”，但“售卖（Sales）”核心业务闭环严重缺位 — **⚠️ 部分修复（方式 1 Phase 1/2 + 收尾接线已落盘，仅待外部政务/银行 SDK 与 Docker IT）**
- **修复记录（2026-12-19）**：按 [2026-12-19-sales-presale-domain-design.md](docs/superpowers/specs/2026-12-19-sales-presale-domain-design.md)（**方式 1：零新建微服务**，严守 `spec/alop-v7.0/` 零改动）完成 Phase 1 + Phase 2 + 收尾接线落地：
  1. **`alop-asset`**：修复 `AssetHierarchyService.java:129` 的 `"ON_SHELF"` 偏差为 `FOR_SALE`/`NOT_FOR_SALE`；`verifyReservationItems` 阻断 `SOLD`/`SALE_RESERVED`；新增 `verifySaleItems`、`reserveResourceForSale`/`releaseResourceFromSale` 乐观 CAS、`POST /internal/asset/v1/sales/verify`、`db/extensions/V100__sales_asset_extension.sql` 及 `SaleTitleTransferredConsumer`（`sales.title.transferred.v1` → `markResourceSold` → `asset.resource.sold.v1`）。
  2. **`alop-tax`**：新增 `SaleTaxBundleService` 与 `POST /internal/v1/tax/calculate-sale-bundle`（零硬编码税率，缺规则 fail-closed `409 TAX_RULE_NOT_FOUND`）。
  3. **`alop-agreement`（`sale/` 子包）**：16 张 `sale_*` 扩展表、`SalePresaleDomain`、`SalePresaleService`（含同事务原子 `mq_outbox` 投递 `sales.billing.requested.v1`、`sales.title.transferred.v1`、`sales.commission.eligible.v1` 与 `markCommissionEligible` CAS、`reconcileUnknownFilings`/`reconcileUnknownMortgages` 事务外查单）、`SalePresaleV1Controller`（`/api/admin/v1/sales/**`）、`AppSalesV1Controller`（`GET /api/app/v1/sales/progress`，严格按 `actor.tenantId()` + `actor.userId()` 过滤并同步 Gateway 路由 `/api/app/v1/sales/**`）、`SaleAgreementInternalController`、`SaleSubscriptionExpireJobConfiguration`、可选 `SaleUnknownQueryJobConfiguration`（`alop.sales.unknown-query-job.enabled=true`，默认 `unknownOnly()` 防腐端口），以及退租探针售卖拦截。
  4. **下游消费、监管户资金与 K8s**：`InternalEventContext` 纳入 `"alop-ap"`；新增 `SaleBillingRequestedConsumer`（`alop-billing`）、`SaleCommissionEligibleConsumer`（`alop-ap`）、`EscrowBankInstructionService`（`alop-finance` 对公按揭/退房 `UNKNOWN` 账本）与 `PaymentLifecycleService.requireActiveEscrowMerchantConfigId` / `createEscrowMerchant`（`409 ESCROW_MERCHANT_NOT_CONFIGURED` fail-closed）；补齐 4 域扩展 DDL 与 `generate_full_init_sql.py` 自动追加；`deployment/k8s/services.yaml` 已为 `alop-asset` 启用 `ALOP_ASSET_CONSUMER_ENABLED=true`，为 `alop-ap` 启用 `ALOP_AP_CONSUMER_ENABLED=true` 并挂载 RabbitMQ 凭据。
  5. **前端页面（统一 `@/` 导入）**：新增 `alop-admin-web/src/api/sales.ts`、`SalesPresaleConsole.tsx` 与 `alop-miniapp/src/api/sales.ts`、`pages/sales/list.vue`。
  6. 已由 `SaleTaxBundleServiceTest`、`SalePresaleDomainTest`、`SalePresaleServiceTest`、`AppSalesV1ControllerTest`、`SaleBillingRequestedConsumerTest`、`SaleCommissionEligibleConsumerTest`、`SaleTitleTransferredConsumerTest`、`EscrowBankInstructionServiceTest`、`PaymentEscrowRoutingTest` 覆盖验证。
- **剩余缺口**：真实住建网签与银行监管/按揭外部 SDK 适配器（当前默认 fail-closed `unknownOnly()`）及 Docker MySQL/RabbitMQ 端到端压测。
- **证据**：全仓 `backend/**/src/main` 检索 `SALE_CONTRACT`、`DEED_TRANSFER`、`DOWN_PAYMENT`、`PROPERTY_SALE`、`SELL_ORDER`、`TITLE_TRANSFER`、`sellable`，仅命中 `alop-asset` 的 **4 个文件**（仅维护了 `sellable` 布尔属性）。
- **问题**：当前实现覆盖了租赁主链路（资产→看房→报价→预约→租赁合同→账单→支付→核销→开票），但缺少售卖业务必须的：
  - 认购书 / 定金与首付比例管控、分期付款计划、按揭/尾款节点；
  - 购房合同、网签备案、面积误差补退差价（实测面积 vs 预售/预测面积）；
  - 产权交接/过户状态追踪、退房违约金/退定规则、销售渠道/经纪人佣金结算。
- **修复建议**：明确产品边界——若 V1 仅交付“租赁”，应在系统定位与文档中收敛范围；若必须支持“租售并举”，需补充售卖域模型、状态机、计费计划、契约与税费差异规则（如印花税/契税/增值税计税方式差异）。

### ISSUE-010 `[架构][资金][业务]` 全仓零定时任务，缺失 `UNKNOWN` 资金核查、超期释放与账务日终调度 — **⚠️ 代码侧 Job 已全部落盘（仅待真实渠道凭据与分布式任务中心）**
- **修复记录（2026-12-19）**：
  1. `ReservationService` 新增无锁批量过期 `expireOverdueReservations(int batchSize)` 与 [ReservationExpireJobConfiguration.java](backend/alop-reservation/alop-reservation-server/src/main/java/com/company/alop/reservation/infrastructure/config/ReservationExpireJobConfiguration.java)（K8s 已启用 `ALOP_RESERVATION_EXPIRE_JOB_ENABLED=true`）。
  2. `alop-payment` 新增 `PaymentProviderQueryPort`（默认 `unknownOnly()`，严禁伪造 `SUCCEEDED`）、`PaymentLifecycleService.reconcileUnknownPayments` / `reconcileUnknownRefunds`（事务外查单、`SUCCEEDED` 经回调校验入账并写入 Outbox、`FAILED`/`CLOSED` 条件 CAS 推进、`UNKNOWN`/`PENDING` 原状保留）与可选启用 [PaymentUnknownQueryJobConfiguration.java](backend/alop-payment/alop-payment-server/src/main/java/com/company/alop/payment/infrastructure/config/PaymentUnknownQueryJobConfiguration.java)。
  3. `alop-tenant` 新增 `TenantExpiryService.expireOverdueTenants`（无锁 `ACTIVE -> EXPIRED` 条件 CAS）与 [TenantExpiryJobConfiguration.java](backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/infrastructure/config/TenantExpiryJobConfiguration.java)（K8s 已启用 `ALOP_TENANT_EXPIRY_JOB_ENABLED=true`）。
  4. `alop-finance` 新增 `FinanceAllocationService.markOverdueReceivables`（无锁 `OPEN`/`PARTIAL` -> `OVERDUE` 条件 CAS）与 [ReceivableOverdueJobConfiguration.java](backend/alop-finance/alop-finance-server/src/main/java/com/company/alop/finance/infrastructure/config/ReceivableOverdueJobConfiguration.java)（K8s 已启用 `ALOP_FINANCE_OVERDUE_JOB_ENABLED=true`）。
  5. `alop-invoice` 新增 `InvoiceProviderQueryPort`（默认 `unknownOnly()`）、`InvoiceService.reconcileUnknownInvoices` / `reconcileUnknownRedFlushes`（事务外查单、条件 CAS + `audit_log`）与可选启用 [InvoiceUnknownQueryJobConfiguration.java](backend/alop-invoice/alop-invoice-server/src/main/java/com/company/alop/invoice/infrastructure/config/InvoiceUnknownQueryJobConfiguration.java)；`alop-agreement` 已落盘 `SaleUnknownQueryJobConfiguration`。
  6. `alop-ap` 新增 `ApPayoutQueryPort`（默认 `unknownOnly()`）、纯 JDK HTTPS `HmacSHA256` `HttpApPayoutQueryAdapter`、`ApPayableService.reconcileUnknownPayouts`（事务外查单、CAS 更新并原子核销 `payable`）与可选启用 [ApPayoutUnknownQueryJobConfiguration.java](backend/alop-ap/alop-ap-server/src/main/java/com/company/alop/ap/infrastructure/config/ApPayoutUnknownQueryJobConfiguration.java)。
  7. `alop-billing` 新增 `BillingService.generateDuePeriodicBills`（基于冻结 `billing_plan_item`，确定性单号 `PLAN-<planItemId>` 防多副本重复出账）与可选启用 [BillingGenerateJobConfiguration.java](backend/alop-billing/alop-billing-server/src/main/java/com/company/alop/billing/infrastructure/config/BillingGenerateJobConfiguration.java)。
  8. 已由 `ReservationServiceTest`、`PaymentLifecycleServiceTest`、`TenantExpiryServiceTest`、`FinanceAllocationServiceTest`、`InvoiceServiceTest`、`SalePresaleServiceTest`、`ApPayableServiceTest`、`BillingServiceTest` 覆盖验证。
- **剩余缺口**：真实支付/税控/网签/银行查单凭据待注入；调度尚未接入分布式任务中心/租约锁（当前靠乐观 CAS 与唯一键幂等保障）。
- **证据**：全仓 `backend/**/src/main` 扫描 `@Scheduled` 与 `XxlJob` 命中 **0 处**。
- **问题**：缺失关键后台自动化任务：
  - 资金 `UNKNOWN` 主动查单（`PaymentUnknownQueryJob`、`RefundUnknownQueryJob`、`InvoiceUnknownQueryJob`、`RedFlushUnknownQueryJob`、`PayoutUnknownQueryJob`）；
  - 业务流转：`ReservationExpireJob`（超时自动释放房源库存）、`BillingGenerateJob`（周期账单生成）、`ReceivableOverdueJob`（逾期滞纳金/状态）、`TenantExpiryJob`（到期自动 `ACTIVE -> EXPIRED`）；
  - 一致性与修复：`ReconciliationImportJob`/`MatchJob`、Outbox 失败补偿与 `SearchRepairJob`。
- **风险**：预约超时永不释放导致虚占库存；支付/退款/开票进入 `UNKNOWN` 后只能永久卡死等待人工发现。
- **修复建议**：引入 XXL-JOB / 受租约保护的调度组件（严禁多副本重复执行无幂等保护的账单/扣费任务），优先实现 `ReservationExpireJob`、`PaymentUnknownQueryJob`、`RefundUnknownQueryJob` 与 `OutboxRelayJob`。

### ISSUE-011 `[安全/审计][mTLS]` `:48100` 与 `:48101` 未实现按路径 X.509 / SPIFFE 客户端主体隔离 — **⚠️ 部分修复（白名单 Filter 已落盘，待签发独立客户端证书后开启）**
- **修复记录（2026-12-19）**：`alop-spring-boot-starter-security` 新增 `MtlsCallerAllowlistFilter`（基于 `LdapName` 解析叶证书 Subject CN、DNS SAN type `2` 与 URI/SPIFFE SAN type `6`，命中受保护前缀且缺失证书或身份不在白名单时 fail-closed 返回 `403`）；`alop-tenant`（`:48100`）与 `alop-iam`（`:48101`）分别新增 `TenantMtlsCallerPolicyConfiguration`（隔离 `admission/`、`directory/`、`support-sessions`、`api/platform/`）与 `IamMtlsCallerPolicyConfiguration`（隔离 `membership/`、`platform/`、`api/platform/`），受 `alop.security.mtls.enforce-caller-allowlist` 控制；已由 `MtlsCallerAllowlistFilterTest` 覆盖验证。
- **剩余缺口**：当前本地/示例 K8s 仍共享同一 `alop-mtls-certs` Secret，故 `ALOP_MTLS_ENFORCE_CALLER_ALLOWLIST` 默认为 `false`；生产上线须为 `alop-gateway`/`alop-iam`/`alop-tenant` 分别签发独立 CN/SPIFFE SAN 证书并开启强制开关。
- **证据**：全仓 `backend/**/src/main` 扫描 `x509` / `spiffe` / `X509Certificate` / `getPeerCertificates`，仅命中 RSA 公钥解析，**0 处**客户端证书主体校验。
- **问题**：`alop-iam`（`:48101`）的 `/internal/iam/v1/membership/verify` 与 `/internal/iam/v1/platform/authorize` 及 `alop-tenant`（`:48100`）的 `/internal/tenant/v1/admission/verify`、`directory/batch-query`、`api/platform/**` 共用单个 `server.ssl.bundle`。同一信任库内任意持有合法客户端证书的服务理论上都能越权调用他方内部接口。
- **修复建议**：在服务侧接入 Spring Security X.509 按路径 CN/SAN 白名单校验，或在 K8s 网格层通过 Istio/Linkerd `AuthorizationPolicy`（SPIFFE ID）限制调用源。

### ISSUE-012 `[安全/审计][Webhook]` 回调验签缺乏多租户/多商户秘钥轮换、时间戳防重放与唯一请求日志 — **⚠️ 部分修复（Nonce 防重放已升级 Redis `SET NX EX`）**
- **修复记录（2026-12-19）**：
  1. `alop-spring-boot-starter-security` 新增 `CallbackReplayGuard` 与 `InMemoryCallbackReplayGuard`；`alop-spring-boot-starter-redis` 新增基于原子 `StringRedisTemplate.opsForValue().setIfAbsent(key, "1", ttl)` 的分布式 `RedisCallbackReplayGuard`（Redis 异常/返回 `null` 时抛出 `CallbackReplayStoreException`）。
  2. `PaymentCallbackV1Controller` 与 `NotificationCallbackController` 均已切换至 `CallbackReplayGuard`（重放返回 `403 REPLAY_DETECTED`，存储故障 fail-closed 返回 `503 REPLAY_STORE_UNAVAILABLE` 以便渠道重试），并接入 `CallbackSecretResolver` 支持 `X-Callback-Key-Id` 多密钥映射及 `activeSecret`/`previousSecret` 无停机双秘钥轮换（未知 `keyId` 严格拒绝，不跨秘钥回退）；[services.yaml](deployment/k8s/services.yaml) 已为 `alop-payment` / `alop-notification` 挂载 `SPRING_DATA_REDIS_PASSWORD` 并启用 `redis` 模式；保留 `NotificationManagementService` 终态保护 CAS。
  3. 已由 `CallbackSecretResolverTest`、`CallbackPublicKeyResolverTest`、`RedisCallbackReplayGuardTest`、`PaymentCallbackV1ControllerTest`、`NotificationCallbackControllerTest` 覆盖验证。
  4. **非对称 RSA2 验签**：`alop-spring-boot-starter-security` 新增纯 JDK `CallbackPublicKeyResolver`（支持 PEM / Base64 X.509 RSA 公钥、`X-Callback-Key-Id` 无回退隔离与主备轮换）；`PaymentCallbackV1Controller` 支持 `X-Callback-Signature-Alg: RSA2|SHA256withRSA|RSA-SHA256`（复用时间戳窗口与 Redis 防重放，未配置返 `503`、未知算法返 `403 UNSUPPORTED_SIGNATURE_ALG`），[secrets.example.yaml](deployment/k8s/secrets.example.yaml) 与 [services.yaml](deployment/k8s/services.yaml) 已按 `optional: true` 挂载 RSA2 公钥占位。
- **剩余缺口**：多商户/多租户动态加载回调公钥/秘钥（当前通过 Secret 映射 `X-Callback-Key-Id` 注入）及真实微信 v3 / 支付宝沙箱联调仍待接入。
- **证据**：
  - [PaymentCallbackV1Controller.java](backend/alop-payment/alop-payment-server/src/main/java/com/company/alop/payment/interfaces/rest/PaymentCallbackV1Controller.java#L42-L47)、[L112-L130](backend/alop-payment/alop-payment-server/src/main/java/com/company/alop/payment/interfaces/rest/PaymentCallbackV1Controller.java#L112-L130)
  - [NotificationCallbackController.java](backend/alop-notification/alop-notification-server/src/main/java/com/company/alop/notification/interfaces/rest/NotificationCallbackController.java#L41-L46)、[L64-L81](backend/alop-notification/alop-notification-server/src/main/java/com/company/alop/notification/interfaces/rest/NotificationCallbackController.java#L64-L81)
- **问题**：
  1. 整个平台支付/通知各自共用单一环境变量秘钥，不支持多商户（`payment_merchant_config`）独立秘钥、不支持多渠道原生非对称验签（微信支付 v3 RSA/AEAD、支付宝 RSA2）与无停机秘钥轮换（`keyId`）。
  2. 未校验回调时间戳窗口（如 ±5 分钟）与 Nonce 防重放；截获的合法报文可被无限重放触发日志膨胀或状态干扰。
  3. `NotificationCallbackController` 仅按 `(channel, provider_code, provider_message_id)` 更新状态，未限制租户归属与终态不可逆（已 `DELIVERED` 可能被晚到的失败回执覆写）。
- **修复建议**：接入按商户/租户维度动态加载的渠道验签适配器（带时间戳+Nonce 窗口及 `keyId` 双秘钥平滑轮换），并在更新回执状态时增加终态保护条件 CAS。

### ISSUE-013 `[业务][多租户]` 租户注销闭环缺失（无跨服务就绪检查与 `finalizeTermination` 触发入口） — **⚠️ 部分修复（8 大财务/税务/结算域只读就绪探针 + 聚合核验器 + `finalize-termination` 入口已落盘）**
- **修复记录（2026-12-19）**：
  1. `alop-tenant` 新增 `CompositeTenantTerminationReadinessChecker`（支持按 `alop.tenant.termination.readiness-urls` 逗号列表携带 `X-Internal-Token` 核验下游只读就绪探针，空列表/缺令牌/任一非 200/非 `ready:true` 一律 fail-closed `blocked()`），并在 `TenantLifecycleV1Controller` 新增 `POST /api/platform/v1/tenants/{tenantId}/finalize-termination` 入口（`TERMINATING -> TERMINATED` 乐观 CAS + `tenant.tenant.terminated.v1`）。
  2. `alop-spring-boot-starter-security` 新增恒定时间 fail-closed `InternalTokenVerifier`；`alop-agreement`、`alop-billing`、`alop-tax`（仅校验 `tenant_id = ?` 租户级规则，全局 `tenant_id=0` 不阻断）、`alop-payment`、`alop-finance`、`alop-invoice`、`alop-ap`、`alop-owner-settlement` 共 **8/8** 核心财务/税务/结算服务均已落盘只读 `GET /internal/{svc}/v1/tenant-termination-readiness` 探针，零 `FOR UPDATE`。
  3. [configmap-common.yaml](deployment/k8s/configmap-common.yaml) 已配置全部 8 条 `ALOP_TENANT_TERMINATION_READINESS_URLS`；[services.yaml](deployment/k8s/services.yaml) 已最小权限为 8 个目标服务挂载 `ALOP_INTERNAL_AUTH_TOKEN`。
  4. 已由 `InternalTokenVerifierTest`、`CompositeTenantTerminationReadinessCheckerTest`、`PaymentTenantTerminationReadinessControllerTest`、`FinanceTenantTerminationReadinessControllerTest`、`OwnerSettlementTenantTerminationReadinessControllerTest`、`TaxTenantTerminationReadinessControllerTest` 覆盖验证。
- **剩余缺口**：合规数据留存归档/销毁工作流待按上线需求扩展；待 Docker/K8s 启动后做跨容器实机联调。
- **证据**：
  - [FailClosedTenantTerminationReadinessChecker.java](backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/infrastructure/security/FailClosedTenantTerminationReadinessChecker.java#L10)
  - [TenantLifecycleService.java](backend/alop-tenant/alop-tenant-server/src/main/java/com/company/alop/tenant/application/service/TenantLifecycleService.java#L57)
- **问题**：`POST /api/platform/v1/tenants/{tenantId}/terminate` 仅能把租户推进到 `TERMINATING`；唯一实现 `TenantTerminationReadinessPort` 的类是恒返回 `blocked()` 的默认实现，且无 `finalizeTermination` REST/任务入口。
- **风险**：租户一旦进入 `TERMINATING` 即永久卡死在该状态，无法核验是否还有在途退款、未结清押金、未开票申请、生效合同或对账差异，无法完成合规退租与数据归档销毁。
- **修复建议**：按业务依赖补齐跨服务只读就绪检查适配器（Contract/Billing/Payment/Finance/Invoice/AP/Reconciliation）及受审计的 `finalizeTermination` 运维入口与数据留存归档流程。

### ISSUE-014 `[运维/部署][安全]` K8s `ingress.yaml` 缺失 TLS、缺失 `/callbacks/` 路由且暴露管理/平台前缀无防护 — **⚠️ 部分修复（待前端迁域）**
- **修复记录（2026-12-19）**：[ingress.yaml](deployment/k8s/ingress.yaml) 已补齐 `tls:`（`alop-admin-tls`/`alop-app-tls`/`alop-platform-tls` 占位 Secret）、`ssl-redirect`/`force-ssl-redirect`/HSTS 注解、`admin.alop.local/callbacks/` 转发至 `alop-gateway:48080`，并拆分独立的 `alop-platform-ingress`（`platform.alop.local` + CIDR 白名单占位），通过 PyYAML 双文档校验。
- **剩余缺口**：`alop-admin-web/src/api/operations.ts` 已支持 `VITE_PLATFORM_API_BASE`（并新增 `finalizeTenantTermination`）可将 `/api/platform/v1/tenants/**` 指向 `platform.alop.local`；待生产构建注入该环境变量后即可在边缘 Ingress 上正式阻断 `admin.alop.local/api/platform/`。
- **证据**：[ingress.yaml](deployment/k8s/ingress.yaml#L1-L51)
- **问题**：
  1. 未配置 `tls:` 证书段（默认明文 HTTP 暴露登录令牌与业务数据）。
  2. 未配置 `/callbacks/` 路由，外部 SMS/邮件回执请求发往 `admin.alop.local/callbacks/notification/...` 会落入 `alop-admin-web` 的 SPA `index.html` 而非 `alop-gateway:48080`。
  3. `/api/platform/`（平台管理员接口）与公网 C 端/回调混在统一 Ingress 规则下，缺乏独立域名/内网 Ingress、IP 白名单与限流注解。
- **修复建议**：强制 HTTPS + HSTS、补齐 `/callbacks/` 路由至 `alop-gateway`、将 `/api/platform/` 拆分为内网/VPN 限定 Ingress，并在 Ingress/网关层配置请求体限制与速率限制。

### ISSUE-015 `[业务]` 外部关键基础设施 Provider 仍为占位或未接入 — **⚠️ 代码与编排层已闭环（仅待部署阶段注入真实商户凭据与沙箱/真机联调）**
- **修复记录（2026-12-19）**：
  1. **IAM 外部身份绑定表与解析器**：新增扩展 DDL [V100__iam_external_identity.sql](backend/alop-iam/alop-iam-server/src/main/resources/db/extensions/V100__iam_external_identity.sql)（`user_external_identity`，严守 `spec/alop-v7.0/` 零改动）与乐观 CAS [JdbcExternalIdentityBindingResolver.java](backend/alop-iam/alop-iam-server/src/main/java/com/company/alop/iam/infrastructure/persistence/repository/JdbcExternalIdentityBindingResolver.java)（严格按 `(provider, app_id, open_id)` + `ACTIVE` 匹配，防跨应用串绑）。
  2. **微信 / 支付宝 OAuth 协议级适配器**：新增 [MiniAppOAuthPort.java](backend/alop-iam/alop-iam-server/src/main/java/com/company/alop/iam/application/service/MiniAppOAuthPort.java)、[WechatMiniAppOAuthAdapter.java](backend/alop-iam/alop-iam-server/src/main/java/com/company/alop/iam/infrastructure/integration/WechatMiniAppOAuthAdapter.java)（HTTPS、禁重定向、2s 超时、占位符 fail-closed `501`）与纯 JDK RSA2 [AlipayMiniAppOAuthAdapter.java](backend/alop-iam/alop-iam-server/src/main/java/com/company/alop/iam/infrastructure/integration/AlipayMiniAppOAuthAdapter.java)（`SHA256withRSA` 请求签名 + 响应验签，防篡改返回 `401`）；经 [MiniAppOAuthConfiguration.java](backend/alop-iam/alop-iam-server/src/main/java/com/company/alop/iam/infrastructure/config/MiniAppOAuthConfiguration.java) 与 `AuthService.loginWithOAuthIdentity(...)` 接线至 `AppAuthV1Controller`。
  3. **支付 / 税控 / 通知 / 对象存储与病毒扫描适配器 + REST 入口接线（零新三方 SDK、全部默认 fail-closed）**：
     - `alop-payment`：[HttpPaymentProviderQueryAdapter.java](backend/alop-payment/alop-payment-server/src/main/java/com/company/alop/payment/infrastructure/integration/HttpPaymentProviderQueryAdapter.java)（HTTPS + `HmacSHA256` 查单，缺失/歧义返回 `UNKNOWN`），接入 `PaymentUnknownQueryJobConfiguration`。
     - `alop-invoice`：[HttpInvoiceProviderQueryAdapter.java](backend/alop-invoice/alop-invoice-server/src/main/java/com/company/alop/invoice/infrastructure/integration/HttpInvoiceProviderQueryAdapter.java)（HTTPS + `X-API-Key` 查单，缺失/歧义返回 `UNKNOWN`），接入 `InvoiceUnknownQueryJobConfiguration`。
     - `alop-notification`：[SmsDeliveryPort.java](backend/alop-notification/alop-notification-server/src/main/java/com/company/alop/notification/application/service/SmsDeliveryPort.java) / [EmailDeliveryPort.java](backend/alop-notification/alop-notification-server/src/main/java/com/company/alop/notification/application/service/EmailDeliveryPort.java) + HTTPS Bearer 适配器，接入 `NotificationV1Controller` 的 `POST /api/admin/v1/notifications/dispatch-{sms,email}`（未配置返回 `501`）。
     - `alop-file`：[ObjectStoragePresignPort.java](backend/alop-file/alop-file-server/src/main/java/com/company/alop/file/application/service/ObjectStoragePresignPort.java) / [VirusScanPort.java](backend/alop-file/alop-file-server/src/main/java/com/company/alop/file/application/service/VirusScanPort.java) + 纯 JDK AWS SigV4 [S3SigV4PresignAdapter.java](backend/alop-file/alop-file-server/src/main/java/com/company/alop/file/infrastructure/integration/S3SigV4PresignAdapter.java) / [HttpVirusScanAdapter.java](backend/alop-file/alop-file-server/src/main/java/com/company/alop/file/infrastructure/integration/HttpVirusScanAdapter.java)，接入 `FileV1Controller` 的 `presign-upload`、`presign-download`（强制 `AVAILABLE` 才可下载）、`scan`（默认 fail-closed `PENDING`）。
  4. **K8s 最小权限编排与配置模板**：[secrets.example.yaml](deployment/k8s/secrets.example.yaml)（21 键全 `CHANGE_ME` 占位）与 [services.yaml](deployment/k8s/services.yaml) 已按最小权限为 `alop-iam` / `alop-payment` / `alop-invoice` / `alop-notification` / `alop-file` 分别挂载 `optional: true` 的 `secretKeyRef`（未注秘钥时 Pod 仍可按 fail-closed 模式安全启动）。
  5. **单测验证**：`JdbcExternalIdentityBindingResolverTest`、`MiniAppOAuthAdapterTest`、`AppAuthV1ControllerTest`、`HttpPaymentProviderQueryAdapterTest`、`HttpInvoiceProviderQueryAdapterTest`、`NotificationDeliveryAdaptersTest`、`NotificationV1ControllerDispatchTest`、`S3SigV4PresignAdapterTest`、`FileV1ControllerTest`。
- **外部上线前置（代码无法替代）**：真实生产商户凭据/证书/API Key（微信 `appId`/`appSecret`、支付宝 PKCS#8 私钥与平台公钥、支付商户秘钥、税控 API Key、SMS/SMTP 网关、MinIO/ClamAV 实例地址与秘钥）须经 SealedSecrets/ESO 注入，并完成真实外部沙箱/真机联调后方可标记生产闭环。
- **证据**：
  - [AppAuthV1Controller.java](backend/alop-iam/alop-iam-server/src/main/java/com/company/alop/iam/interfaces/rest/AppAuthV1Controller.java#L90-L94)（小程序 `code` 登录固定返 `501 OAUTH_PROVIDER_NOT_CONFIGURED`）
  - 全仓无真实微信/支付宝统一下单与查单 SDK、无真实税控开票（如诺诺）对接、无真实 SMS/SMTP 投递、无真实 MinIO 对象存储预签名直传与病毒扫描集成。
- **风险**：现阶段仅能跑通内部状态机与本地模拟链路，无法直接承接真实 C 端小程序登录、真实收付清结算与电子发票交付。
- **修复建议**：按上线优先级分批引入带沙箱 Mock + 真实适配器双模式的防腐层（先小程序 OAuth + 对象存储 + 支付/退款，再电子发票 + SMS/邮件），并通过 Secret Manager 注入凭据。

---

## P2 — 可观测性、合规、前端安全与工程治理

### ISSUE-016 `[运维/部署][可观测性]` Prometheus 告警规则引用的指标在后端零接入 — **⚠️ 部分修复（代码侧指标已全部收口：22/22 Actuator/Prometheus + 5/5 中继 `alop.outbox.backlog` + `UNKNOWN` 存量 Gauge）**
- **修复记录（2026-12-19）**：
  1. `alop-gateway` 及全部 21 个业务 `*-server` 均已引入 `spring-boot-starter-actuator` 与 `micrometer-registry-prometheus`，隔离管理端口 `48090`（`ssl.enabled: false`，仅暴露 `health,prometheus`，开启 `probes`、`show-details: never`，注入 `metrics.tags.application`），K8s 清单切换为 HTTP 探针并补充 `prometheus.io/*` 注解。
  2. 自定义业务指标已落盘：`GatewayJwtTenantFilter` 记录 `alop.gateway.auth.requests`（`outcome`/`reason`）与 `alop.gateway.auth.duration`；`OutboxRelay`（纯 JDK 回调，无 POM 变更）在 5 个中继服务（`agreement`/`asset`/`billing`/`finance`/`payment`）记录 `alop.outbox.relay.events`（`service`/`outcome`）；`PaymentCallbackV1Controller` 记录 `alop.payment.callback.requests`（`kind`/`outcome`）。
  3. 全部 **5/5** 中继服务均已通过后台定时刷新 `AtomicLong` 暴露 `alop.outbox.backlog`（`service`/`status=PENDING|RETRY|DEAD`，避免 `/actuator/prometheus` 抓取时同步查库）：`PaymentBacklogGaugePoller`（另含 `alop.payment.unknown.count{kind="payment|refund"}`）、`AgreementBacklogGaugePoller`（另含 `alop.sales.unknown.count{kind="filing|mortgage"}`）、`AssetBacklogGaugePoller`、`BillingBacklogGaugePoller`、`FinanceBacklogGaugePoller`。已由 `GatewayEdgeSecurityTest`、`PaymentCallbackV1ControllerTest` 及 5 份 `*BacklogGaugePollerTest` 覆盖验证。
- **剩余缺口**：待 Docker/K8s 启动后实测 `/actuator/prometheus` 抓取与 Prometheus 告警规则联动。
- **证据**：
  - [prometheus-alerts.yaml](deployment/k8s/prometheus-alerts.yaml#L15-L48)（引用 `http_server_requests_seconds_*`、`jvm_memory_*`）
  - 全仓 `backend/` 扫描 `spring-boot-starter-actuator` / `micrometer` / `MeterRegistry` 命中 **0 处**。
- **问题**：告警规则在集群部署后将长期处于 `NoData`/失效状态，网关 5xx、超时、JVM OOM、IAM 拒绝率与 Outbox 积压均无实时监控；`TASK-001` §6 要求的认证延迟/并发拒绝指标也尚未埋点。
- **修复建议**：引入 `spring-boot-starter-actuator` + `micrometer-registry-prometheus`（仅内网管理端口暴露 `/actuator/prometheus` 与健康探针，禁止经 Gateway 公网暴露），补充认证/租户准入/Outbox 积压/资金 `UNKNOWN` 业务指标。

### ISSUE-017 `[安全/审计][合规]` 不可篡改 `audit_log` 覆盖面极窄 — **⚠️ 部分修复（已接入 10 大高敏感域并落盘 7–10 年留存、只读 SHA-256 归档导出器与 S3 Object Lock WORM 上传器）**
- **修复记录（2026-12-19）**：
  1. `alop-spring-boot-starter-audit` 新增纯 JDK `AuditLogEntry` 与只追加 `JdbcAuditLogWriter`（对齐冻结 `audit_log` 14 列，严禁 `UPDATE`/`DELETE`，支持调用方事务连接同事务原子落库或独立 `DataSource` 写入）。
  2. 已接入：`TenantLifecycleService`（`suspend`/`resume`/`requestTermination`/`finalizeTermination`）、`FinanceAllocationService.reverseAllocation`、`FinanceEnterpriseService`（`deductSecurityDeposit`/`refundSecurityDeposit`）、`AgreementLifecycleService`（`sign`/`close`）、`SalePresaleService`（预售备案/过户/退房/佣金）、`PaymentLifecycleService`（`createRefund`/`handleRefundCallback`）、`InvoiceService`（`issueBlueInvoice`/`redFlushInvoice`/核销对账）、`ApPayableService`（`recordPayout`/`executePaymentRequest`/`reconcileUnknownPayouts`，同步修复 `executePaymentRequest` 异常路径 `autoCommit` 恢复）、`TaxRuleService`（`publishRule`/`publishDraftRule`）、`PlatformSupportSessionController`（`create`/`revoke`）、`PlatformSigningKeyController`（`rotate`/`retire`）与 `TenantRbacService`（用户/角色/成员变更，不记录密码哈希）。
  3. **合规留存与 WORM 冷归档**：新增 [AuditRetentionPolicy.java](backend/alop-framework/alop-spring-boot-starter-audit/src/main/java/com/company/alop/framework/audit/AuditRetentionPolicy.java)（财务/税务/合同/预售 **10 年 / 3650 天**、IAM/安全 **7 年 / 2555 天**）、只读 [JdbcAuditLogArchiveExporter.java](backend/alop-framework/alop-spring-boot-starter-audit/src/main/java/com/company/alop/framework/audit/JdbcAuditLogArchiveExporter.java)（流式导出 JSONL 并计算 SHA-256 清单摘要，`exportAndArchive` 跳过空批次，绝不 `UPDATE`/`DELETE` 源表）以及纯 JDK AWS SigV4 Object Lock（`COMPLIANCE` 模式）适配器 [S3WormAuditArchiveSink.java](backend/alop-framework/alop-spring-boot-starter-audit/src/main/java/com/company/alop/framework/audit/S3WormAuditArchiveSink.java)（`CHANGE_ME`/未配置 fail-closed、校验摘要防篡改、同步上传 `.jsonl` 与 `.manifest.json`）。
  4. 已由 `JdbcAuditLogWriterTest`、`JdbcAuditLogArchiveExporterTest`、`S3WormAuditArchiveSinkTest`、`PlatformSigningKeyControllerTest`、`FinanceEnterpriseServiceTest`、`PaymentLifecycleServiceTest`、`InvoiceServiceTest`、`ApPayableServiceTest`、`TaxRuleServiceTest`、`SalePresaleServiceTest`、`TenantRbacServiceTest` 覆盖验证。
- **剩余缺口**：待生产注入真实 S3/MinIO Object Lock（WORM）桶地址与凭据并接入定时归档调度。
- **证据**：全仓 `backend/**/src/main` 扫描 `audit_log` / `AuditLog` 仅命中 `alop-integration` 的 [IntegrationTaskService.java](backend/alop-integration/alop-integration-server/src/main/java/com/company/alop/integration/application/service/IntegrationTaskService.java#L248-L273)（共 10 处）。
- **问题**：资金核销/冲正、退费、红冲开票、合同条款变更/终止、押金扣款、租户挂起/恢复/注销、RBAC 角色赋权、秘钥轮换与平台支持会话进入租户等高敏感操作缺乏统一可追溯审计日志（谁、何时、来源 IP、traceId、变更前后快照、原因）。
- **修复建议**：基于 `alop-spring-boot-starter-audit` 落地统一审计表/异步只追加写入与保留策略（如财务/合同类 7–10 年防篡改归档）。

### ISSUE-018 `[安全/审计][前端]` `alop-admin-web` 明文 `localStorage` 存储 JWT 且网关缺限流/CORS/防暴力破解 — **⚠️ 部分修复（Gateway 安全响应头、CORS、Redis 分布式限流 K8s 接线与可选 `HttpOnly` Cookie/CSRF 双模已落盘）**
- **修复记录（2026-12-19）**：
  1. `alop-gateway`：`GatewaySecurityHeadersFilter`、`GatewayRateLimiter` SPI + `InMemoryGatewayRateLimiter` + 原子 Redis Lua `RedisGatewayRateLimiter`（SHA-256 key 摘要、异常自动回退单机有界限流），[gateway-deployment.yaml](deployment/k8s/gateway-deployment.yaml) 已启用 `ALOP_GATEWAY_SECURITY_RATE_LIMIT_STORE=redis` 并挂载 `SPRING_DATA_REDIS_PASSWORD`；`GatewayEdgeSecurityConfiguration` 配置显式非通配符 CORS（含 `X-CSRF-Token`）。
  2. **可选 `HttpOnly; SameSite=Strict` 会话 Cookie + 双提交 CSRF**：`AuthV1Controller`（`alop.security.auth.cookie.enabled=true`）在 `/login`、`/refresh`、`/switch-tenant` 签发 `alop_session`（`HttpOnly; SameSite=Strict[; Secure]`）与 `alop_csrf`（`SameSite=Strict`），在 `/logout` 清除；`GatewayJwtTenantFilter` 支持无 Bearer 时读取单值 `alop_session` 并对 `POST/PUT/PATCH/DELETE` 恒定时间校验 `X-CSRF-Token` == `alop_csrf`（不匹配返 `403 CSRF_TOKEN_INVALID`），向受信任下游注入 `Authorization: Bearer`；[client.ts](alop-admin-web/src/api/client.ts) 支持 `VITE_AUTH_MODE=cookie`（不再将 JWT 写入 `localStorage`，携带 `credentials: 'include'` 与 `X-CSRF-Token`）。
  3. **登录验证码防腐层与 TOTP 底座**：新增 [CaptchaVerificationPort.java](backend/alop-iam/alop-iam-server/src/main/java/com/company/alop/iam/application/service/CaptchaVerificationPort.java) 与纯 JDK HTTPS 适配器 [HttpCaptchaVerificationAdapter.java](backend/alop-iam/alop-iam-server/src/main/java/com/company/alop/iam/infrastructure/integration/HttpCaptchaVerificationAdapter.java)（受 `alop.security.auth.captcha.enabled=true` 控制，启用时缺失 HTTPS 端点或 `CHANGE_ME` 秘钥即 fail-fast，登录时严格校验 `captchaToken` 并在失败/故障时 fail-closed `400`/`403`/`503`）；新增纯 JDK RFC 6238 [TotpVerifier.java](backend/alop-iam/alop-iam-server/src/main/java/com/company/alop/iam/application/service/TotpVerifier.java)（`HmacSHA1` 6 位 30s 步长 + 恒定时间比对）。
  4. 已由 `GatewayEdgeSecurityTest`、`AuthCookieModeTest`、`HttpCaptchaVerificationAdapterTest`、`TotpVerifierTest` 覆盖验证。
- **剩余缺口**：生产构建启用 `VITE_AUTH_MODE=cookie` + `ALOP_SECURITY_AUTH_COOKIE_ENABLED=true` 联调、真实验证码服务凭据注入与用户 MFA 绑定/登录二次挑战流程仍待补齐。
- **证据**：
  - [client.ts](alop-admin-web/src/api/client.ts#L12-L31)（JWT 与 `tenantId` 写入 `localStorage`）
  - 全仓 `backend/` 扫描 `RateLimiter` / `RequestRateLimiter` / `CorsConfiguration` 命中 **0 处**。
- **问题**：一旦存在 XSS 漏洞，攻击者可直接窃取管理端长期有效 JWT；登录接口无按账号/IP 限流、无失败锁定、无 MFA 与真实验证码校验（`captchaToken` 仅解析不校验），易遭撞库与 DoS。
- **修复建议**：管理端建议迁移为 `HttpOnly; Secure; SameSite=Strict` 会话 Cookie（配 CSRF 防护）或缩短 Access Token TTL 并配合安全 CSP；网关层补齐按 IP/租户/用户限流与显式白名单 CORS 策略。

### ISSUE-019 `[安全/审计][IAM]` 缺少密码策略、Refresh Token、密钥轮换 REST API 与 KMS/HSM 托管 — **⚠️ 部分修复（代码侧认证与密码生命周期加固已全部收口，仅待真实 KMS/HSM 托管）**
- **修复记录（2026-12-19）**：
  1. **密码复杂度、历史防复用与强制过期修改**：新增 `PasswordPolicy`（10–256 位、禁空白与用户名、大小写/数字/符号至少三类），接入 `TenantRbacService.createUser`；新增扩展 DDL [V101__iam_password_credential.sql](backend/alop-iam/alop-iam-server/src/main/resources/db/extensions/V101__iam_password_credential.sql)（`user_password_history`、`user_credential_state`）、无锁 CAS `JdbcPasswordCredentialRepository` 与 `PasswordCredentialService`（默认校验最近 `5` 次历史密码防复用、默认 `90d` 最大有效期与管理员 `must_change` 标记，`login`/`refresh` 命中过期返 `403 PASSWORD_EXPIRED`，写入 `IAM_CREDENTIAL`/`PASSWORD_CHANGE` 不可变审计），暴露限流精确路径 `POST /api/admin/v1/auth/password/change`（同步更新 `alop-iam`/`alop-gateway` `public-paths` 与 `GatewayRateLimitFilter`）。
  2. **防暴力破解锁定**：新增 `LoginAttemptGuard` 与 `RedisLoginAttemptGuard`（对账号哈希存储防注入与 PII 泄露，默认 5 次/15m 锁 15m），`AuthService.login` 与 `PasswordCredentialService.changePassword` 对不存在账号同样计数以防账号枚举。
  3. **单次轮换 Refresh Token**：新增 `AuthRefreshTokenStore` 与 `RedisAuthRefreshTokenStore`（仅存 SHA-256 哈希、Redis 原子 `GETDEL` 单次消费防重放），在 `AuthService.refresh` / `logout` 与 `AuthV1Controller`（`POST /api/admin/v1/auth/refresh`）完成接线，同步更新 `alop-iam` 与 `alop-gateway` 精确 `public-paths`。
  4. **受审计密钥轮换 API 与 KMS 信封加密 SPI 运行态接线**：新增 `PlatformSigningKeyController`（`POST /api/platform/v1/signing-keys/{rotate,retire}`，默认复用冻结 `platform:tenant:suspend` 权限并可配置），落盘不可变 `audit_log`；新增 [KeyEncryptionPort.java](backend/alop-iam/alop-iam-server/src/main/java/com/company/alop/iam/application/service/KeyEncryptionPort.java) 解耦 `IamSigningKeyService` 与本地 `AesGcmPrivateKeyCipher`，并提供纯 JDK HTTPS 信封加密适配器 [HttpKmsEnvelopeKeyEncryptionAdapter.java](backend/alop-iam/alop-iam-server/src/main/java/com/company/alop/iam/infrastructure/integration/HttpKmsEnvelopeKeyEncryptionAdapter.java)（本地生成 32 字节 DEK + AES-256-GCM AAD 绑定，DEK 委托 KMS `/wrap`、`/unwrap`）；[IamAuthConfiguration.java](backend/alop-iam/alop-iam-server/src/main/java/com/company/alop/iam/infrastructure/config/IamAuthConfiguration.java) 已支持 `alop.security.auth.key-encryption-provider=kms`（无需本地 `key-encryption-key` 即可装配 `KeyEncryptionPort`/`IamSigningKeyService`/`AuthSessionStore`/`AuthService`，非法或 `CHANGE_ME` 配置启动即 fail-fast），同步更新 [application.yml](backend/alop-iam/alop-iam-server/src/main/resources/application.yml)、[secrets.example.yaml](deployment/k8s/secrets.example.yaml) 与 [services.yaml](deployment/k8s/services.yaml)（`optional: true` 最小权限占位）；已由 `PasswordPolicyTest`、`PasswordCredentialServiceTest`、`AuthHardeningTest`、`PlatformSigningKeyControllerTest`、`HttpKmsEnvelopeKeyEncryptionAdapterTest`、`IamAuthConfigurationTest`、`IamApplicationYamlPolicyTest`、`GatewayApplicationYamlPolicyTest` 覆盖验证。
- **剩余缺口**：生产 KMS/HSM 实例地址与凭据待注入（替代本地 `ALOP_IAM_KEY_ENCRYPTION_KEY`）。
- **证据**：
  - [JwtTokenIssuer.java](backend/alop-iam/alop-iam-server/src/main/java/com/company/alop/iam/application/service/JwtTokenIssuer.java) / [AuthV1Controller.java](backend/alop-iam/alop-iam-server/src/main/java/com/company/alop/iam/interfaces/rest/AuthV1Controller.java#L38)
  - 扫描 `rotateKey` / `SigningKeyController` 命中 **0 处**（仅 `IamSigningKeyService` 内部方法）。
- **问题**：无 `/auth/refresh` 换新机制（用户需反复重登或被迫延长 Access Token TTL）；无密码复杂度/历史防复用/过期强制修改；`ALOP_IAM_KEY_ENCRYPTION_KEY` 仅依赖静态环境变量，缺乏 KMS/HSM 信封加密与可审计的密钥轮换运维接口/Job。
- **修复建议**：补充密码策略与登录失败锁定、短 TTL Access Token + 单次轮换 Refresh Token、受严格平台权限保护的密钥轮换入口，并在生产环境接入 KMS/HSM。

### ISSUE-020 `[架构][可靠性]` 支付服务异常处理分支未在 `finally` 恢复 JDBC `autoCommit` 状态 — **✅ 已修复**
- **修复记录（2026-12-19）**：`PaymentLifecycleService`、`PaymentService`、`OutboxRelay` 与 `PaymentSucceededConsumer` 均已改为捕获 `SQLException | RuntimeException | Error` 并仅在 `committed || rolledBack` 后安全恢复 `conn.setAutoCommit(prev)`。
- **证据**：
  - [PaymentLifecycleService.java](backend/alop-payment/alop-payment-server/src/main/java/com/company/alop/payment/application/service/PaymentLifecycleService.java#L490-L492)（`if (committed) conn.setAutoCommit(prev);`）
  - [PaymentService.java](backend/alop-payment/alop-payment-server/src/main/java/com/company/alop/payment/application/service/PaymentService.java#L139-L141)
- **问题**：当事务抛出异常或发生 `OPTIMISTIC_LOCK_CONFLICT` 回滚后，未在 `finally` 中尝试恢复 `conn.setAutoCommit(prev)`（虽 HikariCP 默认归还连接时会 reset，但切换连接池或直连 DataSource 测试时存在事务状态污染隐患，且与 `TenantLifecycleService` 的 `committed || rolledBack` 严格恢复规范不一致）。
- **修复建议**：参照 `TenantLifecycleService.commitCasTransition` 统一抽取事务模板（或 Spring `TransactionTemplate`），在确认 `committed || rolledBack` 后恢复 `autoCommit` 并捕获 `Error`。

### ISSUE-021 `[运维/部署]` `alop-gateway` 启动日志存在 Spring Cloud Gateway 配置键弃用告警 — **✅ 已修复**
- **修复记录（2026-12-19）**：已将 [application.yml](backend/alop-gateway/src/main/resources/application.yml) 与 [application-local.yml](backend/alop-gateway/src/main/resources/application-local.yml) 的 `spring.cloud.gateway.routes` 迁移为 `spring.cloud.gateway.server.webflux.routes`，并在 `GatewayApplicationYamlPolicyTest` 增加回归断言（禁用旧键、必须定义新键）。注：待 Docker 启动后复核启动日志零弃用告警。
- **证据**：`docker-compose.local.yml` 实机启动日志输出 `spring.cloud.gateway.routes[*]` 已弃用，提示迁移为 `spring.cloud.gateway.server.webflux.routes[*]`（见 [application.yml](backend/alop-gateway/src/main/resources/application.yml#L6) 与 [application-local.yml](backend/alop-gateway/src/main/resources/application-local.yml)）。
- **风险**：Spring Cloud Gateway 后续小/大版本升级时可能直接导致路由配置失效。
- **修复建议**：统一迁移为 `spring.cloud.gateway.server.webflux.routes` 并保留 `GatewayApplicationYamlPolicyTest` 校验。

### ISSUE-022 `[工程治理]` 仓库基线存在长期未提交脏文件、冻结注册表缺口与根目录文档滞后 — **⚠️ 部分修复（根目录 `README.md` 已同步）**
- **修复记录（2026-12-19）**：已更新根目录 [README.md](README.md) 的“当前真实状态”段落，对齐 85 模块 / 22 服务 / OpenAPI 156/156 / 450+ 单测 / `PRODUCTION: NOT READY` 现状。
- **剩余缺口**：既有 7 个脏 POM 与 11 个未跟踪核心源文件仍待独立审查归档；冻结注册表 `TRANSACTION-LOCK-MATRIX.yaml` 缺口与 `SPEC-GAP-TASK-001-002` 仍待治理。
- **证据**：
  - `git status --short` 长期存在 7 个已修改 `pom.xml` 与 11 个未跟踪核心源文件（`alop-common`、`alop-mq`、`alop-outbox`、`alop-tenant-server`），无法直接从干净 `HEAD` clone 构建复现。
  - `spec/alop-v7.0/` 中 `TRANSACTION-LOCK-MATRIX.yaml` 缺失 `CreateTenant` 行，且 `SPEC-GAP-TASK-001-002` 未闭环。
  - 仓库根目录 [README.md](README.md#L55-L65) 仍标注 `Business Implementation NOT STARTED / SKELETON ONLY`，与当前进度脱节。
- **修复建议**：在切分发布分支前单独审查并归档/提交既有基线脏文件，确保干净 `git clone` 即可全绿构建；同步更新根目录 [README.md](README.md) 与 [AGENTS.md](AGENTS.md) 文档导航。

---

## 建议修复优先级路线

1. **立即修复（发布前红线，1–3 天）**：`ISSUE-001`、`ISSUE-002`、`ISSUE-003`、`ISSUE-020`、`ISSUE-021`（直接消除资损、越权锁房与伪造回调漏洞）。
2. **多副本与权限上线前必做（1–2 周）**：`ISSUE-004`、`ISSUE-007`、`ISSUE-008`、`ISSUE-011`、`ISSUE-012`、`ISSUE-016`、`ISSUE-005`、`ISSUE-014`。
3. **商业闭环与合规（2–6 周）**：`ISSUE-006`、`ISSUE-010`、`ISSUE-013`、`ISSUE-015`、`ISSUE-017`、`ISSUE-018`、`ISSUE-019`、`ISSUE-022`；同步确认 `ISSUE-009`（V1 是否先收敛为租赁，二期再补售卖域）。
