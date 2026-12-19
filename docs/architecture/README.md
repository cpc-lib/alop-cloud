# ALOP Cloud V7.0 架构总览

> **业务真源**：冻结基线 `spec/alop-v7.0/`（`ALOP-SaaS V7.0`，禁止修改）。  
> **技术参考**：`YunaiV/yudao-cloud`（仅复用工程组织与通用平台能力，业务模型与一致性由 V7.0 SPEC 决定）。  
> **目录**：[总体架构](#1-总体架构与工程布局) · [安全与一致性](#2-安全准入与分布式一致性) · [SPEC 集成](#3-冻结基线-specalop-v70-集成) · [服务边界与领域规划](#4-22-个-java-服务边界与领域包规划) · [yudao-cloud 适配](#5-yudao-cloud-适配策略与关键差异) · [前端架构](#6-前端工程架构react-管理端与-uniapp-用户端) · [ADR-002](#7-adr-002内部-jwt--iam--gateway-实时-membership-核验桥接)

---

## 1. 总体架构与工程布局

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

**分层原则**：

```text
ALOP V7.0 SPEC → Business Module Boundary → DDD Application / Domain → Infrastructure Adapter
```

### 仓库核心目录（实际布局）

```text
alop-cloud/
├── backend/
│   ├── pom.xml
│   ├── alop-dependencies/          # 统一 BOM（Java 21 / Spring Boot 3.5.x / Spring Cloud 2025.0.x）
│   ├── alop-framework/             # 18 个通用 starter / common / test-support 模块
│   │   ├── alop-common/
│   │   ├── alop-spring-boot-starter-{web,security,tenant,datascope,mybatis,redis,lock,mq,
│   │   │                             idempotency,outbox,inbox,audit,job,observability,
│   │   │                             file-client,integration}/
│   │   └── alop-test-support/
│   ├── alop-gateway/               # 统一网关（:48080）
│   └── alop-{tenant,iam,organization,infra,workflow,asset,reservation,crm,agreement,
│             billing,tax,payment,finance,invoice,ap,owner-settlement,notification,
│             operations,search,file,integration}/   # 每个服务含 api + server 子模块
├── alop-admin-web/                 # React 管理后台（TypeScript + Vite + @/ 别名）
├── alop-miniapp/                   # UniApp 用户端（Vue3 + Vite + Pinia + @/ 别名）
├── deployment/
│   ├── Dockerfile.service          # 通用服务镜像构建模板
│   ├── docker-compose/             # docker-compose.local.yml (14) / full.yml (27)
│   └── k8s/                        # Namespace / ConfigMap / Deployments / Ingress / Alerts / secrets.example.yaml
├── docs/                           # 文档中心（总入口：docs/README.md）
├── scripts/                        # 本地栈、Docker IT、全量 init-full.sql 与浏览器 E2E 脚本
└── spec/alop-v7.0/                 # 冻结业务基线（只读）
```

### Maven `api + server` 与 DDD 四层结构

- `alop-xxx-api/`：仅放 DTO、公开枚举、API Contract 与 Published Event Contract，禁止放 DO、Mapper、Aggregate、RepositoryImpl。
- `alop-xxx-server/` 内部保持四层：

```text
interfaces/      # rest/、internal/（mTLS）、mq/（Consumer）、HMAC Webhook
application/     # command/、query/、service/、saga/、assembler/（用例与事务边界）
domain/          # model/、repository/、service/、policy/、specification/、event/
infrastructure/  # persistence/{entity,mapper,repository,converter}/、client/、mq/、integration/、config/
```

`domain` 禁止依赖 Spring MVC / MyBatis / Redis / RabbitMQ / Flowable / MinIO。

---

## 2. 安全、准入与分布式一致性

### 安全与租户准入边界

- **零信任请求头**：网关与下游统一清洗 `X-User-Id`、`X-Membership-Id`、`X-Alop-*`；`/api/app/v1/**` 与 `/api/admin/v1/**` 均强制经 `DownstreamTenantJwtFilter`（默认 `protectedPathPrefix = "/api/"`）校验 RS256 JWT 与 `X-Tenant-Id` 一致性，禁止回退信任非认证请求头。
- **精确公开路径**：网关与下游 `public-paths` 禁止通配符（由 `*ApplicationYamlPolicyTest` 守护）。
- **外部回调验签**：支付与通知回调统一校验原始报文 `X-Callback-Signature`（HMAC-SHA256 常量时间比对，未配秘钥 fail-closed 返回 `503`，验签失败返回 `403`），严禁信任请求体中的 `signatureValid` 字段。
- **同租户用户越权隔离**：C 端 `/api/app/v1/**` 涉及客户/收件人归属的查询与写入统一按 `actor.userId()` 过滤，忽略请求体伪造的 `customerId`。

### 跨服务一致性与并发模型

```text
Business Local TX
├── business rows (乐观锁 version / 条件 CAS，全仓零 SELECT ... FOR UPDATE)
└── outbox (Claim Token 乐观租约抢占；每服务自有 mq_outbox / mq_inbox，非中央库)
        ↓
     RabbitMQ
        ↓
Inbox + Consumer Local TX (幂等消费 + 死信/人工任务兜底)
```

- **Seata 原则**：默认不使用 Seata AT 作为跨服务正确性方案；只有经 ADR 证明适合的短事务才允许引入。
- **持久化 Saga 典型场景**：Agreement Sign、Resource Transfer、Tenant Provisioning、Tenant DB Migration、Invoice Quota、Refund、AP Payout、Owner Settlement。
- **定时调度（XXL-JOB 规划）**：`ReservationExpireJob`、`AgreementEffectiveJob`、`AgreementExpiryReminderJob`、`RenewalPriorityJob`、`BillingGenerateJob`、`ReceivableOverdueJob`、`DunningEscalationJob`、`PaymentUnknownQueryJob`、`RefundUnknownQueryJob`、`InvoiceUnknownQueryJob`、`RedFlushUnknownQueryJob`、`PayoutUnknownQueryJob`、`ReconciliationImportJob`、`ReconciliationMatchJob`、`NotificationRetryJob`、`SearchRepairJob`、`TenantMigrationJob`、`IntegrationRepairJob`。Job Handler 只允许调用 Application Service。

---

## 3. 冻结基线 `spec/alop-v7.0/` 集成

原始 `alop-saas-spec-v7.0-codegen-ready` 基线包已原样集成至 `spec/alop-v7.0/`，必须保持逐字节不变（提交前以 `git diff --exit-code -- spec/alop-v7.0/` 校验退出码 `0`）。每个服务只通过自身文档指向中央 SPEC，不复制整套 SPEC。

主要内容：
- `00-master/`、`01-architecture/`（ADR）、`02-domain/`（领域规约）
- `03-database/`（16 个域库 Flyway SQL、数据字典与表目录）
- `04-openapi/`（21 份 OpenAPI 契约，当前 **156/156** 精确对齐，详见 [implementation/README.md](../development/implementation/README.md#1-openapi-端点覆盖审计156156)）
- `05-events/`（Event JSON Schema）、`06-state-machines/`（状态机与 BPMN）
- `07-registries/`、`08-tests/`（测试/并发/混沌方案）、`09-operations/`（Runbook）
- `10-codegen/`、`11-test-data/`、`12-task-bundles/`（33 个任务上下文包）、`13-acceptance/`（Release Gates）、`tasks/`

---

## 4. 22 个 Java 服务边界与领域包规划

全仓共 **22 个 Java 可执行服务**（`alop-gateway` + 21 个 `*-server`），遵循“领域自治、禁止跨库直读/直写”。

| 服务 | 端口 | MySQL 库名 | DDL 来源 | Fat JAR Classifier | 核心职责 |
|---|---:|---|---|---|---|
| `alop-gateway` | `48080` | - | - | default | 统一入口、防伪头清洗、本地 RS256 验签、并行 mTLS 核验 IAM/Tenant 准入 |
| `alop-tenant` | `48100` | `alop_tenant` | Flyway (`tenant`) | `exec` | 租户生命周期（乐观 CAS）、v2 开通 Saga、内部准入与批量目录查询 |
| `alop-iam` | `48101` | `alop_iam` | Flyway (`iam`) | `exec` | 登录/登出、Redis 会话、DB 加密 RS256 密钥与 JWKS、平台授权、租户内 RBAC |
| `alop-organization` | `48102` | `alop_organization` | Flyway (`organization`) | default | 组织树、管理团队、Resource ACL 与行级 DataScope 评估 |
| `alop-infra` | `48103` | `alop_infra` | 辅助 DDL | default | 系统配置、字典、敏感凭据引用与运行元信息 |
| `alop-workflow` | `48104` | `alop_workflow` | 辅助 DDL | default | 审批流实例与任务编排（Flowable 运行表不是业务真相） |
| `alop-asset` | `48105` | `alop_asset` | Flyway (`asset`) | default | 资产/空间/资源层级、冲突组、装修改造、车位与水电表读数 |
| `alop-reservation` | `48106` | `alop_reservation` | Flyway (`reservation`) | `exec` | 预约防重（规范排序乐观 CAS + 占用区间重叠校验） |
| `alop-crm` | `48107` | `alop_crm` | Flyway (`crm`) | default | 线索、客户、商机、报价单与看房预约 |
| `alop-agreement` | `48108` | `alop_agreement` | Flyway (`agreement`) | `exec` | 合同生命周期、签署流程、交接单与房源转移 |
| `alop-billing` | `48109` | `alop_billing` | Flyway (`billing`) | `exec` | 计费规则、可追溯账单明细与水电/物业/停车计费 |
| `alop-tax` | `48110` | `alop_tax` | Flyway (`tax`) | default | 税率规则与有效税率计算 |
| `alop-payment` | `48111` | `alop_payment` | Flyway (`payment`) | `exec` | 支付单/尝试/交易、退款与 HMAC-SHA256 验签回调 |
| `alop-finance` | `48112` | `alop_finance` | Flyway (`finance`) | default | 应收、收款、双乐观锁核销、押金、对账与借贷平衡总账 |
| `alop-invoice` | `48113` | `alop_invoice` | Flyway (`invoice`) | default | 开票申请、配额控制与交付指令 |
| `alop-ap` | `48114` | `alop_ap` | Flyway (`ap`) | default | 供应商、应付账款与付款申请 |
| `alop-owner-settlement` | `48115` | `alop_owner_settlement` | Flyway (`owner-settlement`) | default | 业主信息与业主结算 |
| `alop-notification` | `48116` | `alop_notification` | Flyway (`notification`) | default | 规则/模板/偏好、站内信与 SMS/Email HMAC 回执回调 |
| `alop-operations` | `48117` | `alop_operations` | 辅助 DDL | default | 售后/维修工单（C 端按 `customer_id` 隔离） |
| `alop-search` | `48118` | -（内存索引） | - | default | 租户隔离检索索引（无 JDBC 依赖） |
| `alop-file` | `48119` | `alop_file` | 辅助 DDL | default | 文件对象元数据、绑定关系与租户存储配额 |
| `alop-integration` | `48120` | `alop_integration` | Flyway (`integration`) | default | 集成任务、导入导出、人工介入与审计 |

> **说明**：16 个 Flyway 域库与 4 个辅助库（`alop_infra`、`alop_workflow`、`alop_operations`、`alop_file`）的本地全量初始化脚本统一由 `scripts/generate_full_init_sql.py` 生成；`exec` classifier 表示该模块被其他 Maven 模块测试编译引用，需以 `-exec.jar` 启动。

### 各域核心不变量与领域子包

- **`alop-tenant`**：`tenant / plan / quota / feature / config / route / provisioning / migration / retention`。缺失 `TenantContext` 必须 fail-closed。
- **`alop-iam`**：`user / membership / role / permission / auth / oauth / session / supportsession`（由 `yudao-module-system` 重点改造）。
- **`alop-organization`**：`organizationunit / managementteam / membership / resourceresponsibility / acl`。
- **`alop-workflow`**：`processdefinition / businessprocesslink / approvalpolicy / taskprojection`；`infrastructure/flowable/`。**Flowable Runtime Table != Business Truth**。
- **`alop-asset`**：`asset / space / resourceunit / conflictgroup / valuation / offering / listing / availability / occupancy / parking / meter`；统一 `ResourceUnit` 模型。
- **`alop-reservation`**：`reservation / scheduleguard / availability / conflict / priority`；时间区间统一 `[start, end)`，最终真相来自 MySQL `resource_schedule_guard` + `resource_occupancy`（Redis 锁仅作优化），整租/分租通过 `ResourceConflictGroup` 互斥。
- **`alop-crm`**：`lead / customer / opportunity / viewing / quotation / activity / task / assignment / lostreason`；主链路：`Lead -> Assignment -> QUALIFIED -> Customer/Opportunity -> Matching -> Viewing -> Quotation -> Reservation -> CONTRACTING -> WON`。
- **`alop-agreement`**：`agreement / item / party / snapshot / change / renewal / termination / resourcetransfer / handover / signature / saga`；一份合同支持多个 `AgreementItem`，禁止 `contract.room_id` 单资源模型。
- **`alop-billing`**：`billingrule / billingplan / bill / billitem / calculator / utility / tariff / propertyfee / parkingfee`；历史规则按版本 + `effectiveFrom` 固化，支持 1~12 月账期与起止日折算。
- **`alop-tax`**：`taxcategory / taxrule / taxsnapshot`；Billing/Invoice 固化税率快照，禁止用新税率回算历史。
- **`alop-payment`**：`paymentorder / paymentattempt / paymenttransaction / refund / merchantconfig / callback`（`infrastructure/provider/{wechat,alipay,unionpay}/`）。模型：`PaymentOrder -> PaymentAttempt -> PaymentTransaction`，**`UNKNOWN` 为一等状态**。
- **`alop-finance`**：`receivable / collection / allocation / allocationreversal / customeradvance / adjustment / writeoff / refundreservation / securitydeposit / unidentifiedcollection / accounting / reconciliation / dunning / promisetopay`。**`Bill != Receivable`、`Payment SUCCESS != Receivable SETTLED`**。链路：`PaymentSucceeded -> Collection -> Allocation -> Receivable -> AccountingEntry`。
- **`alop-invoice`**：`application / quota / invoice / relation / redflush / reissue / delivery`（`infrastructure/provider/nuonuo/`）。链路：`Eligible Allocation -> InvoiceQuotaReservation -> Application -> Invoice -> RedFlush -> Quota Restore -> Reissue`。
- **`alop-ap`**：`supplier / supplierinvoice / payable / paymentrequest / approval / payout / payouttransaction`；AR 与 AP 严格分离。
- **`alop-owner-settlement`**：`owner / settlementrule / eligibility / settlementbatch / statement / adjustmentbatch`。链路：`Allocated Revenue -> SettlementRule -> OwnerSettlementBatch -> OwnerStatement -> AP Payable -> Payout`。
- **`alop-notification`**：`template / recipient / preference / message / delivery / dedup / retry / receipt`；渠道 `IN_APP / SMS / EMAIL`，业务服务仅发事件，禁止直调 SMS/SMTP SDK。
- **`alop-operations`**：`workorder / maintenance / renovation / cleaning / inspection / handoveroperation / security / customerissue / sla / conflicttask`；装修/维修须检查未来 Reservation/Occupancy，冲突生成 `ConflictTask`。
- **`alop-search`**：派生读模型（`Resource` / `Listing` / `Customer` / `Agreement` SearchDocument），仅经 `MySQL TX -> Outbox -> RabbitMQ -> Consumer -> Search` 同步，禁止双写。
- **`alop-file`**：`FileObject / FileMetadata / FileBinding / StorageQuota / VirusScanResult`；业务表只存 `fileId`，不散落对象存储 URL。
- **`alop-integration`**：管理 Provider 凭据元数据、Secret 引用、`IntegrationTask`、Webhook Inbox、熔断状态与集成审计；Secret 本体禁止写入普通业务表。

---

## 5. `yudao-cloud` 适配策略与关键差异

参考仓库：`https://github.com/YunaiV/yudao-cloud`。禁止直接让 yudao CRM、Pay、BPM、Mall 的表模型反向决定 ALOP 业务。

| `yudao-cloud` | ALOP | 策略 |
|---|---|---|
| `yudao-dependencies` | `alop-dependencies` | KEEP-CONCEPT |
| `yudao-framework` | `alop-framework` | KEEP + REWRITE |
| `yudao-gateway` | `alop-gateway` | KEEP-CONCEPT |
| `yudao-module-system` | `alop-iam` | REFACTOR |
| `yudao-module-infra` | `alop-infra` | REFACTOR |
| `yudao-module-bpm` | `alop-workflow` | REFACTOR |
| `yudao-module-pay` | `alop-payment` | PROVIDER REFERENCE ONLY |
| `yudao-module-crm` | `alop-crm` | BUSINESS/UI REFERENCE ONLY |
| `yudao-module-report` | Read Model / React | OPTIONAL REFERENCE |
| `yudao-ui` | `alop-admin-web` | DROP, REWRITE WITH REACT（11 个业务控制台） |
| `member` / `mall` / `erp` / `wms` / `mes` / `iot` / `ai` / `im` | - | DROP |

**关键差异**：
- `TenantContext` 仅来自已验签 JWT 与实时认证 Membership，拒绝信任任意客户端 `X-Tenant-Id`。
- 跨服务一致性采用本地事务 + Outbox/Inbox + RabbitMQ + Saga，默认不用 Seata AT。
- 全仓业务与 Outbox 均采用乐观锁 CAS / Claim Token 租约，零 `SELECT ... FOR UPDATE`。
- Flowable 仅编排审批流，不作为业务真相；`yudao-pay` 仅参考渠道接入，支付聚合与 HMAC 回调由 ALOP 自主实现。

---

## 6. 前端工程架构（React 管理端与 UniApp 用户端）

两套前端统一禁止跨目录 `./`、`../` 相对导入，全量使用 `@/` 路径别名。

### React 管理后台（`alop-admin-web/`）

```text
alop-admin-web/src/
├── api/            # 后端域 API 封装
├── components/     # 通用 UI 与 PermissionGuard 按钮级权限组件
├── layouts/        # 主框架布局
├── router/         # 路由配置
├── stores/         # 状态管理
├── hooks/
├── permissions/    # 权限码映射
└── features/       # 当前已集成 11 个业务控制台（资产/合同/财务/组织/RBAC/运维搜索/CRM预约/支付退款/开票税务/AP业主结算/通知租户）
```

### UniApp 用户端（`alop-miniapp/`）

- **当前状态**：**25/25** 交互页面已对接 `/api/app/v1/**`（12 个 `@/api/*` 模块 + `pages/login/index.vue`），命令请求自动附带 `Idempotency-Key`；`vue-tsc`、`build:h5`（含同源 `/api/` 代理）与 `build:mp-weixin` 均通过，并在 14 容器 Compose + 无头 Chrome CDP 跑通登录与实时房源链路。
- **待外部验证**：微信开发者工具真机联调与真实 OAuth 小程序 `code` 交换服务接入（当前对未校验 `code` 登录 fail-closed 返回 `501 OAUTH_PROVIDER_NOT_CONFIGURED`）。
- **业务闭环**：`Auth -> Home -> Resource/Listing -> Viewing -> Quotation -> Reservation -> Agreement -> Handover -> Bill -> Payment -> Invoice -> WorkOrder -> Notification -> Mine`。
- **目录**：`src/{api,components,config,constants,hooks,pages,store,types,utils}/`。用户端不得自行判定资金、合同与排期的最终状态，所有真相必须来自后端。

---

## 7. ADR-002：内部 JWT / IAM / Gateway 实时 Membership 核验桥接

- **状态**：`ACCEPTED`（仅针对内部桥接契约；公开登录与 Token 生命周期另见 [implementation/README.md §6](../development/implementation/README.md#6-workstream-biam-登录加密-rs256-密钥jwks-与-redis-会话)）。
- **端点**：`POST /internal/iam/v1/membership/verify`
- **传输**：mTLS；调用方身份为 `alop-gateway`；用户原始令牌保留在 `Authorization` 请求头中。
- **请求**：`Authorization` + `X-Selected-Tenant-Id`；无 JSON 请求体。
- **响应**：`userId`、`tenantId`、`membershipId`。
- **准入逻辑**：IAM 独立校验 RS256 JWT，并实时查询 `platform_user` 与 `tenant_user_membership` 的 `ACTIVE` 状态（零正向缓存）。
- **失败语义**：`401 TENANT_CONTEXT_REQUIRED`、`403 TENANT_ACCESS_DENIED`；传输或 DB 故障返回 `5xx`（Gateway fail-closed 映射为 `503`，零重试、零正向缓存）。
- **边界约束**：不修改冻结 V1 DDL（`iam/V1__init.sql`、`tenant/V1__init.sql`）与公开 `iam.yaml`；Gateway 清洗伪造头（`X-User-Id`、`X-Membership-Id`、`X-Alop-*`），仅在 `ServerWebExchange` 属性中传递 `TenantContext`，强制 `500ms` 超时与 `128` 有界并发。租户生命周期状态（`CREATING`/`ACTIVE`/`SUSPENDED`/`TERMINATED`）由 `alop-tenant`（`TASK-002`）独立负责，Gateway 通过 `Mono.zip` 与 IAM 并行核验，不跨库读取 Tenant 表。
