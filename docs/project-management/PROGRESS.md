# ALOP Cloud 真实进度台账（PROGRESS）

> 更新时间：2026-12-30  
> 当前主干：`main`（冻结基线 `spec/alop-v7.0/` 零改动，`git diff --exit-code -- spec/alop-v7.0/` 退出码 `0`）  
> 历史交付归档（2026-12-26–28）：[archive/PROGRESS-2026-12-deliveries.md](archive/PROGRESS-2026-12-deliveries.md) · 阶段发版说明：[RELEASE-NOTES-2026-12-29.md](RELEASE-NOTES-2026-12-29.md)（历史：[RELEASE-NOTES-2026-12-28.md](RELEASE-NOTES-2026-12-28.md)）

---

## 0. 当前验证基线总览

| 校验项 | 入口 / 范围 | 最新实测结果 |
| --- | --- | --- |
| **全仓 88 模块打包** | `mvn -f backend/pom.xml clean package "-Dmaven.compiler.useIncrementalCompilation=false" -B` | **88/88 BUILD SUCCESS**（`22/22` 可执行 Fat JAR，含 `AlopTransactionFactory`、`alop-spring-boot-starter-sentinel` & `alop-spring-boot-starter-rpc`） |
| **全仓单元测试** | `mvn -f backend/pom.xml clean package "-Dmaven.compiler.useIncrementalCompilation=false" -B` | **1,114/1,114 PASS**（全仓 88/88 模块 / 352 测试套件，含全仓 18/18 Dubbo 3 Triple 统一契约回环测试、53 项并发清零、Redis Lua 锁/幂等与诺诺回调防重放，`0 Failures / 0 Errors / 0 Skipped`） |
| **真实中间件 Docker IT** | `python scripts/verify_rabbit_mysql_docker.py`（MySQL 8.4 + RabbitMQ 3.13 + Redis 7） | **14/14 IT 类 / 55/55 PASS**（本轮最新复跑 `35.19s`，含跨发票/退款额度互斥、Durable Saga `claim_token` 并发围栏、支付防重入账/防超额退款及真机 Redis 7 `IntegrationRedisConcurrencyIT` 16 并发 Lua 锁/幂等压测，临时容器零残留） |
| **生产集群部署与真机/压测演练** | `kubectl kustomize deployment/k8s-overlays/prod-ha \| kubectl apply --dry-run=server -f -` + `rotate_mtls_certs.py --k8s-drill` + `verify_miniapp_release.py` + `run_load_and_resilience_drill.py` | **4/4 全绿**：K8s `v1.37.0` 服务端 Dry-Run **`72` 对象通过**；mTLS 三阶段 TLS 1.3 + K8s Secret 轮换 **ALL PHASES PASSED**；微信小程序主包 **`864.4 KB / 2,048 KB`** 零内网泄露；32 容器 **8 场景（A–H）** 压测/CAS 竞态（预订 `1` 胜 / `11` `409`、AP 请款 `1` 胜 / `11` `409`、组织多部门替换 `12/12 200` 零死锁严格 1 主部门、Gateway `X-Trace-Id` `100/100` 零串号 `480.6 RPS`）/Sentinel 动态限流（`429=55`，Prometheus `0→55`，恢复 `50/50`）**ALL SCENARIOS PASSED**；详单见 [PRODUCTION-DEPLOYMENT-AND-DRILL-RUNBOOK.md](../operations/PRODUCTION-DEPLOYMENT-AND-DRILL-RUNBOOK.md) |
| **Nacos + Sentinel + Dubbo 3 + 强 Token 17 大全业务闭环（空库冷启动）** | `start_local_stack.py --skip-build --nacos-rpc` → `seed_demo_data.py` → `verify_closed_loops.py --nacos-url http://127.0.0.1:8848`（`alop-local-e2e` **32/32 容器 healthy**） | **75/75 PASSED, 0 FAILED**（L1–L17 全绿：完整覆盖全部 22 服务核心、次级与非资金辅助域，含 L11 业主托管分成 3/3、L12 预售认购过户 6/6、L13 供应商批量付款回执 2/2、L14 CRM 线索/商机/带看/报价/预订 3/3、L15 HR 请假 Dubbo 3 审批门禁与运维 SLA/ES 3/3、L16 真实 RustFS SigV4 上传下载 SHA-256 校验与集成任务/导入导出 2/2、L17 通知多通道与 HMAC 防重放 2/2） |
| **三端前端生产构建与单测** | `alop-admin-web` (`test` & `build`) + `alop-miniapp` (`typecheck` & `test` & `build:h5` & `verify_miniapp_release.py`) | **全部 PASS**：管理端单测 **`5/5 PASS`**（零 Node ESM 警告）+ 构建 `7.17s`（零 chunk 告警 / 零循环分包）；小程序 `vue-tsc --noEmit` **0 报错** + 单测 **`4/4 PASS`** + H5 & 微信小程序生产包 **`864.5 KB / 2,048 KB`**（零内网泄露、零 `./`/`../` 跨目录相对导入） |
| **21 库空库 DDL 烟雾与灾备恢复演练** | `python scripts/verify_empty_db_extensions_smoke.py` + `python scripts/backup_and_restore_drill.py` | **2/2 全绿**：21/21 服务空库迁移与并发唯一索引全过；21 库一致热备（`510 KB → 32 KB gzip` + SHA-256）→ 异库冷恢复 **`21/21` 库 / `394/394` 张表 / `5/5` 并发索引 / `6/6` 金丝雀行 100% 一致**（零残留容器） |
| **上线前静态门禁（K8s / Grafana / Nacos / RBAC / 红线审计）** | `python scripts/verify_production_readiness.py`（已接入 `.github/workflows/ci.yml` 4 阶段全门禁 CI） | **`GO_LIVE_GATE: ALL CHECKS PASSED`**（`SPEC_EXIT=0`、`k8s_docs=82` 含 Alertmanager、`dubbo_ports=21/21`、`dubbo_providers=18/18`、`internal_tokens=21/21`、`redis_mounts=11/11`、`outbox_relays=9/9`、`saga_recovery=true`、`cb_replay=3/3(redis+ts)`、`jobs=10/10` 分布式锁、`worker_strides=21/21(>=32)`、`nacos_ns=alop`、`gov_alerts=4/4`、`secret_parity=38/38`、Grafana `3` 份生产大盘 / `24` 条 PromQL、HR/报价审批门禁双开、`RBAC 75/75` 权限全覆盖、5 份 Nacos JSON 零密文、前端 0 相对导入、Mapper XML 0 悲观锁 / 0 `Map resultType` / 0 MySQL `SET` 求值隐患） |
| **冻结基线与代码门禁** | `git diff --exit-code -- spec/alop-v7.0/`、前端 `@/` 别名、Mapper/Controller/RPC 零无类型 `Map` | **全部通过（`SPEC_EXIT=0`）** |

---

## 0.0 Nacos 注册中心 + Sentinel 三层治理 + Apache Dubbo 3 Triple RPC（✅ 已完成并实测 32 容器 54/54 全绿，2026-12-29）

> 设计文档：[2026-12-29-nacos-sentinel-dubbo3-design.md](../superpowers/specs/2026-12-29-nacos-sentinel-dubbo3-design.md) · 发版说明：[RELEASE-NOTES-2026-12-29.md](RELEASE-NOTES-2026-12-29.md)。采用方案 A（12 个原子提交），冻结基线 `spec/alop-v7.0/` 零改动。

- **BOM 与治理框架 Starter**：
  - [alop-dependencies/pom.xml](../../backend/alop-dependencies/pom.xml) 按严格优先级对齐 `Spring Boot 3.5.0`、`Spring Cloud 2025.0.0`、`Spring Cloud Alibaba 2025.0.0.0`（Nacos Client `3.0.3` / Sentinel `1.8.9`）与 `Apache Dubbo 3.3.8` Triple（显式声明 4 个 Dubbo 制品 + `fastjson2:2.0.58`，规避 `dubbo-bom:3.3.8` 传递 `prometheus-metrics-bom:1.7.0` 覆盖 Spring Boot 3.5.0 `1.3.6` 导致运行时 `NoSuchMethodError`），并排除 `sentinel-apache-dubbo3-adapter` 传递的旧版 Dubbo 3.0.9；
  - 新增 [`alop-spring-boot-starter-sentinel`](../../backend/alop-framework/alop-spring-boot-starter-sentinel/pom.xml)（Web MVC v6x `BlockExceptionHandler` 返回标准 `ApiEnvelope` `429 RATE_LIMITED` / `503 SERVICE_DEGRADED` + `alop.sentinel.blocked` 指标 + YAML 基线规则加载器）；
  - 新增 [`alop-spring-boot-starter-rpc`](../../backend/alop-framework/alop-spring-boot-starter-rpc/pom.xml)（`AlopDubboConsumerAuthFilter` + `AlopDubboProviderAuthFilter` 强制校验强 Token 与正整数 `x-tenant-id` 并立即剥离 `x-internal-token`、传播 `traceId` 至 MDC；`AlopDubboSentinelFallback` fail-closed 绝不伪造成功；`AlopDubboRpcTest` 4/4 PASS 含真实 Triple HTTP/2 回环、Java 21 `record` `List<Long>` FastJSON2 JSONB 往返与 Sentinel `FlowRule` 阻断验证）。
- **网关 Nacos `lb://` + Sentinel WebFlux 治理**：
  - `alop-gateway` 接入 `spring-cloud-starter-loadbalancer` + `spring-cloud-alibaba-sentinel-gateway` + `sentinel-datasource-nacos`，新增 [GatewaySentinelBlockRequestHandler.java](../../backend/alop-gateway/src/main/java/cc/ivera/alop/gateway/governance/GatewaySentinelBlockRequestHandler.java)、[GatewaySentinelConfiguration.java](../../backend/alop-gateway/src/main/java/cc/ivera/alop/gateway/governance/GatewaySentinelConfiguration.java) 与 [application-nacos.yml](../../backend/alop-gateway/src/main/resources/application-nacos.yml)（保留 `iam-client` SSL bundle 支撑 `lb://alop-iam` / `lb://alop-tenant` HTTPS mTLS，`GatewaySentinelGovernanceTest` + 全套网关测试 **43/43 PASS**）。
- **6 大核心跨服务链路迁移 Dubbo 3 Triple（双模式平滑切换）**：
  - `OrganizationDataScopeRpcService`（`alop-organization:20802` → `alop-spring-boot-starter-datascope` 自动覆盖全部下游业务服务）
  - `WorkflowApprovalRpcService`（`alop-workflow:20804` → 抽入 `alop-spring-boot-starter-rpc` 共享 `DubboWorkflowApprovalAdapter`，统一覆盖 `alop-operations`（工单报价 + HR 请假）、`alop-agreement`（合同审批）、`alop-finance`（退租结算）、`alop-payment`（大额出款），401/403 严格抛 `INTERNAL_AUTH_FAILED`）
  - `AssetReservationVerifyRpcService`（`alop-asset:20805` → `alop-reservation` 权威价与冲突组校验）
  - `ReservationCommitRpcService`（`alop-reservation:20806` → `alop-agreement` 签约 Saga 预订提交/查单/补偿释放）
  - `PaymentInternalRpcService`（`alop-payment:20811` → `alop-finance` 退款查单/押金出款、`alop-ap` 应付提现；严守无 `markPaymentSuccess`、Sentinel 降级/超时恒映射 `UNKNOWN`、鉴权失败抛 `INTERNAL_AUTH_FAILED`）
  - `FinanceInternalRpcService`（`alop-finance:20812` → `alop-invoice` 额度预占/释放、`alop-agreement` 关单门禁、`alop-payment` 押金出款回写及 `RefundReservationSaga` 退款额度预占/确认/释放）
  - 所有消费端均绑定 `retries = 0`（严禁对资金/预订提交操作盲目重试）与 `alop.rpc.enabled` 双模式开关（关闭时自动回退既有 HTTP `/internal/**` 适配器，既有内部端点全部保留）。
- **全 21 服务推广、部署交付与 32 容器真实联调排障（`3988baa6`）**：
  - 全部 21 个下游服务统一接入 `alop-spring-boot-starter-sentinel` + `alop-spring-boot-starter-rpc` 与标准化 Nacos/Sentinel/Dubbo 配置（确定性 Triple 端口 `20800..20820`、`qos-enable: false`、`retries: 0`、`register-mode: all`、`dubbo.application.protocol: tri`、`nacos.config.enabled: false` 防密文入 Nacos；`alop-iam` & `alop-tenant` 声明 `metadata.secure: "true"`）；
  - 真实 32 容器冷启动联调捕获并修复 6 项关键生产/部署隐患：① 移除 `dubbo-bom:3.3.8` 解决 Prometheus `1.7.0`/`1.3.6` 冲突；② 为双构造器 `OrganizationDataScopeRpcServiceImpl` 补齐 `@Autowired`；③ `register-mode: all` + `application.protocol: tri` 解决并行冷启动 `No provider available`；④ RPC `record` 列表字段由 `List.copyOf` 统一改为 `new ArrayList<>(...)` 解决 FastJSON2 JSONB 反序列化 `TYPED_ANY -110`；⑤ 全量切换至显式 Nacos 命名空间 **`alop`**（`application*.yml` + Compose `?namespace=alop` + K8s `configmap-common.yaml` + `seed_nacos_sentinel_rules.py` 自动建空间），根除 Nacos Client 3.0.3 与 Nacos Server 2.5.1 在默认 `public`/空串命名空间下的 200ms 轮询风暴与网关动态规则热推送漏收（稳态 Config 请求降至 `0` QPS）；⑥ 为 Compose 24 项健康检查补齐 `start_period: 60s` + `retries: 40`、为 `start_local_stack.py` 补全 3 份漏列扩展迁移 SQL、并使 `seed_demo_data.py` 在 100% 全新空库下完全自洽；
  - [docker-compose.local.yml](../../deployment/docker-compose/docker-compose.local.yml) 与 [docker-compose.full.yml](../../deployment/docker-compose/docker-compose.full.yml) 新增 `nacos`（`v2.5.1`，`8848`/`9848`）与 `sentinel-dashboard`（`1.8.8`，`8858`）；[start_local_stack.py](../../scripts/start_local_stack.py) 新增 `--nacos-rpc` 一键拉起并调用 [seed_nacos_sentinel_rules.py](../../scripts/seed_nacos_sentinel_rules.py) 自动创建 `alop` 命名空间并发布 [deployment/nacos/sentinel-rules/](../../deployment/nacos/sentinel-rules/) 非密文 JSON 规则；
  - 新增 [deployment/k8s/nacos-sentinel.yaml](../../deployment/k8s/nacos-sentinel.yaml)、同步 21 服务 K8s `dubbo-tri` 端口、`alop-infra` `ALOP_GOVERNANCE_GATEWAY_ACTUATOR_URL`、`configmap-common.yaml`、`secrets.example.yaml` / `external-secrets.example.yaml`（全部 `CHANGE_ME*`）及 `prometheus-alerts.yaml`（完整 4 项 Sentinel/RPC 告警：`AlopGatewaySentinelBlockSpike` / `AlopServiceSentinelBlockSpike` / `AlopDubboRpcDegradeSpike` / `AlopDubboRpcAuthRejected`）；
  - **微服务治理与流控观测中心（`alop-infra` + `alop-admin-web`）**：提供观测接口 `GET /api/admin/v1/infra/governance/snapshot`、`GET /sentinel-rules`、`GET /audit-logs`（`@RequirePermission("audit:view")`）及受控热调接口 `PUT /api/admin/v1/infra/governance/sentinel-rules/{dataId}`（`@RequirePermission("tenant:role:manage")`、严格 5 份 `dataId` 白名单、数值边界与敏感词拦截、热推 Nacos 并写入不可变 `SECURITY` 审计日志），同步实时抓取 `alop-gateway` Prometheus `alop_sentinel_gateway_blocked_total`；管理端「组织与治理 / 微服务治理」页（[GovernanceConsole.tsx](../../alop-admin-web/src/features/governance/GovernanceConsole.tsx)）完整支持 4 大视图（拓扑筛选、6/6 Dubbo 3 契约观测、Sentinel 阈值在线热调与 JSON 原文抽屉、不可变「变更审计」日志表）；[seed_demo_data.py](../../scripts/seed_demo_data.py) 新增零依赖 AWS SigV4 灌数器自动初始化 RustFS `alop-listings-public` 匿名只读桶与 6 张实景房源图（彻底消除冷启动图片 `ERR_BLOCKED_BY_ORB`）；
  - **实测结果（`alop-local-e2e`，100% 空库冷启动 32/32 容器 healthy）**：全仓 88 模块打包与单测 **`1,083/1,083 PASS`**（`22/22` Fat JAR）、13 类真实中间件 Docker IT **`50/50 PASS`**、三端前端（Admin Web + MiniApp H5 + 微信小程序）全部构建通过、`scripts/verify_production_readiness.py` 6 项静态上线门禁全绿、`verify_closed_loops.py --nacos-url http://127.0.0.1:8848` **`75/75 PASSED, 0 FAILED`**（L1–L17 全绿，覆盖全部 22 微服务）。

### 次级业务域全闭环加固（L11–L13）与真实 MySQL 8.4 缺陷根除（2026-12-29）
- **业主托管分成双向事件闭环（L11，`alop-owner-settlement` ↔ `alop-ap` ↔ `alop-payment`）**：
  - `alop-owner-settlement` 补齐 AMQP/Outbox/Inbox 能力与 `InternalEventContext` 白名单，`approveBatch` 在同事务写入符合冻结 Schema 的 `owner-settlement.statement.approved.v1` Outbox 事件；`alop-ap` 新增 `OwnerSettlementBatchApprovedConsumer`（Inbox 幂等）自动生成 `AP-OSB-{batchId}` 应付单；
  - `alop-payment` 新增 `POST /api/admin/v1/withdraws/{id}/confirm-bank-receipt`（强制 SoD 双人复核、禁止绕过 `UNKNOWN`、同事务写 `payment.withdraw.succeeded.v1` Outbox）；
  - `alop-ap` 新增 `WithdrawSucceededConsumer`（Inbox 幂等）自动将 `payment_request` 置为 `EXECUTED`、所有明细 `payable` 置为 `PAID`、记录 `payout_order` 出款回执并写 `ap.payout.completed.v1` Outbox；`alop-owner-settlement` 新增 `ApPayoutCompletedConsumer` 自动将批次从 `APPROVED` 推进至 `SETTLED`。
- **预售与产权销售全生命周期闭环（L12，`alop-agreement` ↔ `alop-billing` / `alop-ap` / `alop-asset` / C 端）**：
  - `SalePresaleV1Controller` 补全 6 项核心生命周期端点（`confirm-deposit`、`milestones` 查询/结清、`mortgages`、`commissions` 计提/生效）并同步更新管理端 `SalesPresaleConsole.tsx`；全链路串行验证多单元 CAS 防重占 `409` → 签约 Outbox 自动在 `alop-billing` 生成 `SBILL-*` → `UNKNOWN` 安全网签备案 → 3% 分档面积补差追加账单 → 佣金生效自动在 `alop-ap` 生成 `AP-COM-*` → 5-Gate 过户拦截与放行后自动经 `alop-asset` 置 `SOLD` 并发射 `asset.resource.sold.v1` → C 端 `/api/app/v1/sales/progress` IDOR 隔离 → SoD 退房双人复核。
- **供应商多单批量请款与完整出款回执闭环（L13，`alop-ap` ↔ `alop-payment`）**：
  - 验证强 Token `/internal/ap/v1/operations/payables`（`403/201`）、跨供应商混拼请款拦 `400`、多笔应付单合并生成 `¥6200` 批量请款单 → 经 Dubbo 3 Triple 桥接 `alop-payment` 创建 `PENDING_REVIEW` 提现单 → SoD 自审 `403` / 复核员登记银行回单 `200` → RabbitMQ 回写 `alop-ap` 双单同时 `PAID` + `payout_order` 回执 + `audit_log` 留痕；同步在 `seed_demo_data.py` 补齐缺失的 `4068` (`ap:payment-request:create`) 与 `4069` (`owner:settlement:view`) 权限。
- **真实 32 容器 MySQL 8.4 联调顺手根除的 3 类隐藏生产缺陷**：
  1. **MySQL `UPDATE ... SET` 从左到右求值陷阱（全仓 9 处修复）**：将 `ApMapper.xml`（2 处）、`SalePresaleMapper.xml`（2 处）、`FinanceMapper.xml`（5 处）中的 `status = CASE WHEN ...` 全部前置到金额列变更之前，根除全额付款/核销/冲正/部分定金在 MySQL 8.4 下状态误判问题；
  2. **Spring 托管 `SqlSessionFactory` 显式本地事务边界（5 服务统一加固）**：为 `OwnerSettlementService`、`WithdrawOrderService`、`SalePresaleService`、`ApPayableService` 与 `JdbcAssetRepository`（3 处 Outbox 写入点）统一补齐 `autoCommit=false` 本地事务切换，保障业务写与 Outbox 严格同事务提交；
  3. **Dubbo 3 DataScope 首调超时加固**：`AlopDataScopeAutoConfiguration` 中 `OrganizationDataScopeRpcService` 超时由 `1500ms` 调整为 `3000ms`，消除 32 容器冷启动首调超时。
- **管理端 / 小程序 UI 全链路对齐与仓库级上线门禁固化**：
  - [WithdrawApprovalPanel.tsx](../../alop-admin-web/src/features/payment/WithdrawApprovalPanel.tsx) 新增**「登记回单（SoD 双人复核）」**弹窗对接 `POST /api/admin/v1/withdraws/{id}/confirm-bank-receipt`；
  - [ApOwnerConsole.tsx](../../alop-admin-web/src/features/ap/ApOwnerConsole.tsx) 新增应付多选批量请款、**「批量请款单台账」**（一键填入出款桥）与**「业主结算批次台账」**（行内审批转 AP），并修复 [finance.ts](../../alop-admin-web/src/api/finance.ts) `approveSettlement` 误将 `version` 放在 JSON body 而非 `?version=` 查询参数的契约缺陷；
  - [SalesPresaleConsole.tsx](../../alop-admin-web/src/features/sales/SalesPresaleConsole.tsx) 与 [sales.ts](../../alop-admin-web/src/api/sales.ts) 补齐付款里程碑加载与单期结清、按揭放款登记、渠道佣金计提生效（自动转 AP）；[alop-miniapp/src/pages/sales/list.vue](../../alop-miniapp/src/pages/sales/list.vue) 补齐 `NOT_SUBMITTED` / `REJECTED` / `REVOKED` 备案状态中文文案；
  - 沉淀仓库级上线静态门禁 [scripts/verify_production_readiness.py](../../scripts/verify_production_readiness.py)，单命令校验冻结基线 `spec/alop-v7.0/`、K8s 68 份清单与 `36/36` `secretKeyRef` 双向一致性、Nacos 5 份 Sentinel JSON 零密文、双端 0 相对导入及后端 Mapper XML 0 悲观锁 / 0 `Map resultType` / 0 MySQL `SET` 从左到右求值隐患。

### 非资金辅助域全闭环优化（L14–L17）与平台级契约/RBAC 补洞（2026-12-29）
- **CRM 全生命周期闭环加固（L14，`alop-crm` + `alop-gateway` + `alop-admin-web`）**：
  - 修复 `CrmV1Controller.convertLead` 未校验/更新 `crm_lead` 状态的漏洞，在 [CrmCustomerService.java](../../backend/alop-crm/alop-crm-server/src/main/java/cc/ivera/alop/crm/application/service/CrmCustomerService.java) 实现单事务原子 CAS 转化（缺失 `404`、重复转化 `409`）；新增 `advanceOpportunityStage` 按冻结 `crm/STATE-MACHINE.md` 严控商机阶段流转（`LOST` 必填原因、支持重开）并同事务写入 `opportunity_stage_history`；新增 `listLeads` / `listOpportunities` / `completeViewing`（并在网关补齐 `/api/admin/v1/viewings/**` 路由）；[CrmReservationConsole.tsx](../../alop-admin-web/src/features/crm/CrmReservationConsole.tsx) 补齐线索转化、商机流转与报价单全链路操作。
- **HR 请假审批门禁全环境启用（L15，`alop-operations` ↔ `alop-workflow`）**：
  - 在 `docker-compose.local.yml`、`docker-compose.full.yml`、`deployment/k8s/services.yaml` 为 `alop-operations` 统一开启 `ALOP_OPERATIONS_HR_LEAVE_APPROVAL_GATE_ENABLED=true`（纳入 `verify_production_readiness.py` 门禁守护），使员工请假提交实机经 Dubbo 3 `WorkflowApprovalRpcService` 驱动 `hr-leave-approval` 并强制 SoD 自审拦截（`403`）与审批流前置拦截（`409`）。
- **文件中心（RustFS）↔ 集成运维跨服务闭环与 4 处前端真实缺陷修复（L16，`alop-file` + `alop-integration` + `alop-admin-web`）**：
  - [IntegrationTaskService.java](../../backend/alop-integration/alop-integration-server/src/main/java/cc/ivera/alop/integration/application/service/IntegrationTaskService.java) 与 [IntegrationV1Controller.java](../../backend/alop-integration/alop-integration-server/src/main/java/cc/ivera/alop/integration/interfaces/rest/IntegrationV1Controller.java) 补齐 `POST /tasks`（`OPEN` + 审计）、`GET /exports`、`POST /exports/{id}/complete`（绑定 `fileId`）、`GET /imports`、`POST /imports/{id}/complete`（行统计校验与终态推进）并统一显式本地事务边界；
  - 修复前端 4 处真实契约缺陷：① [IntegrationFileConsole.tsx](../../alop-admin-web/src/features/integration/IntegrationFileConsole.tsx) 修正任务状态枚举（`OPEN`/`WAITING_MANUAL` 替代 `PENDING`/`MANUAL_REQUIRED`）与审计表字段（`action` 替代 `actionCode`）；② [integrationFile.ts](../../alop-admin-web/src/api/integrationFile.ts) 与 [ResourceMediaStudio.tsx](../../alop-admin-web/src/features/asset/ResourceMediaStudio.tsx) 修正 `PresignedUrl` 返回契约（去掉不存在的 `configured` 判断，使图片直传 RustFS 真正生效）；③ [NotificationTenantConsole.tsx](../../alop-admin-web/src/features/notification/NotificationTenantConsole.tsx) 解析后端 `channelJson` 字符串修复「触达通道」列恒显 `-` 的问题；④ [seed_demo_data.py](../../scripts/seed_demo_data.py) 自动初始化 RustFS 私有桶 `alop-assets`。
- **通知定向投递 + 平台全量 75/75 `@RequirePermission` 补齐 + L14–L17 自动化编排（L17）**：
  - `alop-notification` 扩展 `EnqueueNotificationReq` 支持可选 `recipientRefId` 定向入队 C 端站内信；
  - 审计并补齐 `seed_demo_data.py` 缺失的 22 项 `@RequirePermission`（`4070..4091`，覆盖 CRM 报价、通知中心、未识别收款、水电抄表、车位与商户管理），并在 `verify_production_readiness.py` 固化 **`75/75` RBAC 权限种子对账门禁**；
  - [verify_closed_loops.py](../../scripts/verify_closed_loops.py) 扩充 **Loops 14–17（共 17 大闭环 / 75 项断言）** 并在 32 容器栈 100% 实机跑通 **`SUMMARY: 75/75 PASSED, 0 FAILED`**，同步捕获并修复 [InternalIntegrationStatusController.java](../../backend/alop-integration/alop-integration-server/src/main/java/cc/ivera/alop/integration/interfaces/internal/InternalIntegrationStatusController.java) 在 `/internal/**` 区误依赖 `alop.tenantContext` 属性导致返回 `400` 的真实生产缺陷（改为兼容解析经 `InternalZoneGuardFilter` 校验的 `X-Tenant-Id`）；随后清理全部 32 容器并复跑 `verify_rabbit_mysql_docker.py`（**13/13 IT 类 / `50/50 PASS`**，零残留容器）。

### 生产集群高可用加固、mTLS 轮换、真机发布预检与压测演练（2026-12-29）
> 完整手册与实测指标见：[PRODUCTION-DEPLOYMENT-AND-DRILL-RUNBOOK.md](../operations/PRODUCTION-DEPLOYMENT-AND-DRILL-RUNBOOK.md)。
- **K8s 生产高可用拓扑与基础清单缺陷修复**：
  - 修复 [deployment/k8s/cronjobs.yaml](../../deployment/k8s/cronjobs.yaml) 全部 3 个 CronJob 的认证头（`X-Internal-Auth-Token` → `X-Internal-Token` + 补齐 `X-Tenant-Id`）以及 [deployment/k8s/gateway-deployment.yaml](../../deployment/k8s/gateway-deployment.yaml) 的 `alop-mtls-certs` 卷挂载与 `iam-client` SSL Bundle；
  - 新增基础 [deployment/k8s/kustomization.yaml](../../deployment/k8s/kustomization.yaml) 与生产高可用叠加层 [deployment/k8s-overlays/prod-ha/](../../deployment/k8s-overlays/prod-ha/kustomization.yaml)（3 节点 MySQL 持久化 Nacos 集群、8 项关键服务 PDB、2 项零信任 NetworkPolicy、开启强 Token 内部区与 Nacos/Sentinel/Dubbo 3），同步在 `secrets.example.yaml` / `external-secrets.example.yaml` 补齐 `NACOS_MYSQL_USER` / `NACOS_MYSQL_PASSWORD`（`CHANGE_ME` 占位，`secret_parity=38/38`）；
  - 实机 `docker-desktop` Kubernetes `v1.37.0` 执行 `kubectl kustomize deployment/k8s-overlays/prod-ha | kubectl apply --dry-run=server -f -` 一次性通过全部 **`72` 个服务端对象校验**（退出码 `0`）。
- **零停机三阶段 mTLS 证书轮换实测**：新增 [scripts/rotate_mtls_certs.py](../../scripts/rotate_mtls_certs.py)，通过 JDK 21 真实 TLS 1.3 双向握手验证 Phase 1（Gen-1）→ Phase 2（双 CA 重叠期 Gen-1↔Gen-2 互通）→ Phase 3（吊销旧 CA 后 Gen-1 fail-closed 拒绝），并在集群临时命名空间完成 4 阶段 `alop-mtls-certs` Secret 实机轮换（`MTLS_ROTATION_DRILL: ALL PHASES PASSED`）。
- **微信小程序真机发布包体优化与审计**：补齐 [alop-miniapp/src/manifest.json](../../alop-miniapp/src/manifest.json) 隐私协议与定位声明，移除未使用的管理端大图并优化 5 张实景 JPEG（主包体 **`4,586.7 KB → 864.4 KB / 2,048 KB`**）；新增 [scripts/verify_miniapp_release.py](../../scripts/verify_miniapp_release.py) 通过 `MINIAPP_RELEASE_AUDIT: ALL CHECKS PASSED`（29 页面 / 4 TabBar、隐私声明合规、0 内网地址泄露）。
- **5 场景实机压测捕获并根除 P0 MyBatis 事务边界缺陷**：
  - 新增 [scripts/run_load_and_resilience_drill.py](../../scripts/run_load_and_resilience_drill.py)，首轮 12 并发同房源 CAS 抢占压测捕获 MyBatis-Spring `SpringManagedTransactionFactory` 忽略 `openSession(false)` 导致真实 MySQL 8.4 双重预订（`{200: 2, 409: 10}`）的框架级 P0 缺陷；
  - 在 `alop-spring-boot-starter-mybatis` 新增 [AlopTransactionFactory.java](../../backend/alop-framework/alop-spring-boot-starter-mybatis/src/main/java/cc/ivera/alop/framework/mybatis/AlopTransactionFactory.java)（通过 `SqlSessionFactoryBeanCustomizer` 统一装配至全部 21 个微服务），在非 `@Transactional` 显式调用 `openSession(false)` 时强制启用真实 `autoCommit=false` 的 `LocalJdbcTransaction` 并安全兜底回滚，一次根治全仓 36+ 处调用点（`AlopTransactionFactoryTest` 2/2 PASS，全仓单测 **1,085/1,085 PASS**，Docker IT **50/50 PASS**）；
  - 重打全部 22 个 Fat JAR 后重跑 32 容器 5 场景演练全绿（`LOAD_AND_RESILIENCE_DRILL: ALL SCENARIOS PASSED`）：场景 A 公开目录 **`118.8 RPS`**（`200/200`）、场景 B Dubbo 3 DataScope **`31.1 RPS`**（`160/160` 权限 100% 精准）、场景 C 12 并发 CAS 竞态严格 **`1` 胜出 (`200`) / `11` 冲突 (`409`)，零超卖，`p99=311.3ms`**、场景 D Nacos 热推 `count=5` 实测拦截 **`55` 次 `429 RATE_LIMITED`** 且 Prometheus `alop_sentinel_gateway_blocked_total` 同步跳升 `0.0 → 55.0`，恢复基线后 `50/50 200 OK`（`396.8 RPS`，`p99=42.4ms`），随后完成核心闭环复核并零残留清理容器。

### 全仓 53 项（15 P0 / 24 P1 / 14 P2）无锁并发缺陷系统性清零加固（2026-12-30）
> 严守零 `SELECT ... FOR UPDATE` / `LOCK IN SHARE MODE`、零修改冻结基线 `spec/alop-v7.0/`、零无类型 `Map` 与零真实秘钥红线，覆盖全部框架 Starter、Gateway 与 21 个下游微服务，共新增 **8 份并发约束扩展 DDL**（`finance V102`、`payment V103`、`iam V103`、`organization V102`、`asset V107`、`operations V103`、`workflow V102`、`file V101`）：
- **框架 Starter 与网关**：`alop-spring-boot-starter-saga` 落地原子初始抢占租约、`claimById` 状态/退避护栏、`claimDue` 鲜读与 `claim_token` 围栏写校验及 `saveStep` 1062 自愈；`alop-gateway` `TraceCorrelationWebFilter` 根除 Netty EventLoop MDC 串号；`DownstreamTraceMdcFilter` / `OutboxRelay` / `IdempotencyGuard` / `AlopRpcSecurityContext` 全面补齐并发隔离与不可变快照。
- **财务与账单（`alop-finance` / `alop-billing`）**：新增 `V102__finance_allocation_quota_reservation.sql`（`payment_allocation` 原子 `reserved_invoice_amount` / `reserved_refund_amount` / `version` 计数器），消除发票/退款/冲正三向 TOCTOU 竞争；押金出款预占余额并封锁 `CLOSED` 态；`MybatisFinanceRepository` 严格 `version = expected AND version < new` CAS；`PaymentSucceededConsumer` 遇 CAS 失配重入队防丢账；对账重跑与账单重算/电费规则统一 CAS 化。
- **资金域（`alop-payment` / `alop-ap` / `alop-invoice` / `alop-owner-settlement` / `alop-tax`）**：新增 `V103__payment_tx_notnull_unique.sql` 消除 `NULL` 绕过 `uk_channel_trade` / `uk_provider_refund`；支付尝试、退款与 AP 请款统一在本地事务首句对父行执行有序乐观版本 CAS（防超退/超请款与死锁）；提现异常映射 `UNKNOWN` 且桥接先 `claim` 再调支付；电票红冲/发票/投递模型引入持久化版本字段并将额度释放移至事务提交后；集中消除多处 `SnowflakeIdGenerator` 重复 workerId 实例化；支付/通知回调遇可重试 `503` 释放防重放 Nonce。
- **IAM / 组织 / 基础设施（`alop-iam` / `alop-organization` / `alop-infra`）**：新增 `V103__iam_role_version.sql` 与 `V102__organization_concurrency_guards.sql`（`membership_dept_guard` + `organization_tree_version` + 唯一主部门生成列索引），单事务完成 JWT 密钥轮换、角色版本 CAS、Redis Lua 原子登录失败计数、多部门替换零死锁串行收敛；`alop-infra` 落地 Redis Lua 原子月度地理配额、单飞（Single-Flight）缓存击穿防护与 Nacos `casMd5` 乐观锁推送。
- **资产 / 搜索 / 运维 / 审批流 / 通知 / 合同 / 文件 / CRM / 预订**：新增 `asset V107`（单调 `prelist_version` + `uk_lm_source`）、`operations V103`（每工单至多 1 条活跃派单唯一索引）、`workflow V102`（同业务至多 1 条 `RUNNING` 审批实例）与 `file V101`（`uk_file_binding_unique`）；过户落 `SOLD` 与 Inbox 同事务提交；工单报价禁止已开账单回退且单发计费事件；HR 请假先 CAS `DRAFT → PENDING` 再触发审批流；通知重试单事务原子幂等重放；合同交接/竞租采用条件 `INSERT ... SELECT` 与多单元升序锁序；CRM/预订仓储全面补齐严格 `version` 校验。
- **全维度实机回归验收**：全仓 88 模块单测 **`1,106/1,106 PASS`**（`22/22` Fat JAR）；真实 MySQL 8.4 / RabbitMQ / Redis Docker IT **`13/13 IT 类 / 53/53 PASS`**；32 容器空库冷启动实机 **8 场景（A–H）压测全绿**（含新增 AP 请款 12 并发严格 `1` 胜 / `11` `409`、组织多部门替换 12 并发 `12/12 200` 零死锁严格 1 主部门、Gateway `X-Trace-Id` 20×100 `100/100` 零串号 `480.6 RPS`）且 **17 大全业务闭环 `75/75 PASSED, 0 FAILED`**；`verify_production_readiness.py` 全绿（`SPEC_EXIT=0`）。

### SRE 生产可观测性、21 库灾备演练、前端自动化单测与 CI 全门禁升级（2026-12-30）
- **小程序 `vue-tsc` 类型修复与双端核心单元测试**：修复 [alop-miniapp/src/pages/resource/detail.vue](../../alop-miniapp/src/pages/resource/detail.vue) `filteredGallery` 联合类型导致 `vue-tsc --noEmit` TS2339 报错；基于 Node 原生 `node:test` + `@/` 路径别名钩子（零新增三方依赖）为 `alop-admin-web`（[admin-core.test.ts](../../alop-admin-web/tests/admin-core.test.ts)，`5/5 PASS`：64 位雪花 ID 精度保真、401 清理与事件派发、RBAC 16 菜单权限矩阵与流程状态机）与 `alop-miniapp`（[miniapp-core.test.ts](../../alop-miniapp/tests/miniapp-core.test.ts)，`4/4 PASS`：金额格式化、Haversine 距离/商圈定位与登录守卫重定向）补齐自动化单元测试。
- **Grafana 三大生产大盘 + Alertmanager 路由模板**：新增 [deployment/monitoring/grafana/](../../deployment/monitoring/grafana/) 下 3 份大盘 JSON（Gateway & Sentinel / 财务 Saga 对账 / 22 服务 JVM 与 HikariCP，共 `24` 条 PromQL）与 [deployment/k8s/alertmanager.example.yaml](../../deployment/k8s/alertmanager.example.yaml)（全 `CHANGE_ME_*` 占位），均纳入 `verify_production_readiness.py` 自动门禁。
- **21 库空库烟雾扩展与自动化热备/冷恢复灾备演练**：将 [scripts/verify_empty_db_extensions_smoke.py](../../scripts/verify_empty_db_extensions_smoke.py) 扩充至全部 **21 个服务数据库**并校验全部 8 份并发护栏 DDL；新增 [scripts/backup_and_restore_drill.py](../../scripts/backup_and_restore_drill.py) 并在真实 MySQL 8.4 双容器实测 **`21/21` 库 / `394/394` 张表 / `5/5` 并发索引 / `6/6` 金丝雀行 100% 一致恢复**（零残留容器）。
- **GitHub Actions CI 全门禁升级**：升级 [.github/workflows/ci.yml](../../.github/workflows/ci.yml) 为 4 阶段并行全门禁流水线（静态安全 + TLS 1.3 mTLS 轮换 / 21 库 DDL 烟雾 + DR 灾备演练 / 88 模块单次打包 + 55 项真机 Docker IT / 双端单测 + `vue-tsc` + 微信小程序 2MB 发布审计）。
- **多副本 K8s 残余并发边界清零**：
  - `alop-spring-boot-starter-redis` 新增基于原子 Lua 的 [RedisDistributedLockClient.java](../../backend/alop-framework/alop-spring-boot-starter-redis/src/main/java/cc/ivera/alop/framework/redis/RedisDistributedLockClient.java)（`SET NX PX` + ownerToken 比较删/续期 + `runIfAcquired`）、[RedisIdempotencyGuard.java](../../backend/alop-framework/alop-spring-boot-starter-redis/src/main/java/cc/ivera/alop/framework/redis/RedisIdempotencyGuard.java)（`executionToken` 围栏状态机）与 `AlopRedisConcurrencyAutoConfiguration`，并通过真实 Redis 7 16 并发 Docker IT（[IntegrationRedisConcurrencyIT.java](../../backend/alop-framework/alop-test-support/src/test/java/cc/ivera/alop/framework/test/support/IntegrationRedisConcurrencyIT.java)，14/14 IT 类 / `55/55 PASS`）；
  - 全部 4 个外部 `UNKNOWN` 查单定时任务（`SaleUnknownQueryJob` / `ApPayoutUnknownQueryJob` / `InvoiceUnknownQueryJob` / `WithdrawUnknownQueryJob`）接入 `DistributedLockClient.runIfAcquired(...)` 非阻塞多副本租约护栏；
  - 收口 [OperationsServiceConfiguration.java](../../backend/alop-operations/alop-operations-server/src/main/java/cc/ivera/alop/operations/infrastructure/config/OperationsServiceConfiguration.java) 同 Pod 重复 `SnowflakeIdGenerator`，并将 [deployment/k8s/services.yaml](../../deployment/k8s/services.yaml) 21 个 StatefulSet `WORKER_ID` 升级为 32 步长全局不重叠区间（`32..703`）且纳入 `verify_production_readiness.py` 静态门禁。
- **生产配置闭环、回调防重放补齐与全量定时任务 Redis 分布式锁统一（2026-12-30）**：
  - **诺诺电子发票回调防重放与密钥轮换对齐**：升级 [InvoiceCallbackV1Controller.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/interfaces/rest/InvoiceCallbackV1Controller.java) 与新增 [InvoiceCallbackConfiguration.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/infrastructure/config/InvoiceCallbackConfiguration.java)，补齐 `X-Callback-Timestamp` 窗口校验（`403 TIMESTAMP_REQUIRED / TIMESTAMP_EXPIRED`）、`X-Callback-Nonce` + `RedisCallbackReplayGuard` 分布式防重放（`403 REPLAY_DETECTED` / `503 REPLAY_STORE_UNAVAILABLE` 及可重试 `503` 释放 Nonce）与 `X-Callback-Key-Id` 双秘钥轮换，严守 `TENANT_DIRECT` 独立秘钥零回退；
  - **全量 10/10 定时任务分布式锁 & 11/11 Redis Starter 统一装配**：为 `alop-agreement` / `alop-ap` / `alop-billing` / `alop-finance` / `alop-invoice` / `alop-reservation` / `alop-tenant` 及 `alop-iam` / `alop-infra` 统一装配 `alop-spring-boot-starter-redis` 与 `management.health.redis.enabled`，并为其余 6 个定时任务（`PaymentUnknownQueryJob`、`SaleSubscriptionExpireJob`、`BillingGenerateJob`、`ReceivableOverdueJob`、`ReservationExpireJob`、`TenantExpiryJob`）全部补齐 `DistributedLockClient.runIfAcquired(...)` 非阻塞多副本租约护栏（[PaymentUnknownQueryJobSchedulerTest.java](../../backend/alop-payment/alop-payment-server/src/test/java/cc/ivera/alop/payment/infrastructure/config/PaymentUnknownQueryJobSchedulerTest.java)）；
  - **K8s 生产清单关键缺口修复**：修复 `prod-ha` 强 Token 内部区下 `alop-infra` / `alop-notification` / `alop-search` 缺失 `ALOP_INTERNAL_AUTH_TOKEN` 导致启动失败的隐患（`21/21` 全覆盖），补齐 `11/11` Redis 密码挂载与 `ALOP_INVOICE_CALLBACK_REPLAY_STORE=redis`，并在 [configmap-common.yaml](../../deployment/k8s/configmap-common.yaml) 全局开启 `ALOP_SAGA_RECOVERY_ENABLED=true` 与 `ALOP_INVOICE_CALLBACK_REQUIRE_TIMESTAMP=true`（同时开启 `alop-billing` 周期出账与 `alop-agreement` 认购过期定时任务），通过 Kubernetes `v1.37.0` 72 对象服务端 Dry-Run（`exit 0`）；
  - **前端构建卫生与静态门禁升级**：优化 [alop-admin-web/vite.config.ts](../../alop-admin-web/vite.config.ts) 保持 `antd`/`@ant-design`/`rc-*` 单一无环 chunk 消除构建告警并补齐 `alop-admin-web/package.json` `"type": "module"` 消除 Node 单测警告；将 `21/21` 内部区 Token、`11/11` Redis 依赖与密码挂载、`3/3` 回调防重放、`9/9` Outbox、`ALOP_SAGA_RECOVERY_ENABLED=true` 与 `10/10` 定时任务分布式锁全部固化到 [scripts/verify_production_readiness.py](../../scripts/verify_production_readiness.py)。
- **全微服务同步内部调用统一收口至 Dubbo 3 Triple + Nacos（11 契约 / 16 提供方服务 / 18 `@DubboService`，2026-12-30）**：
  - **IAM ↔ Tenant 平台双向 Triple RPC**：新增 `IamPlatformRpcService`（`alop-iam:20801`，`authorizePlatform` / `verifyMembership`，登记 `tenant-header-exempt-methods: [authorizePlatform]` 并强制校验强 `x-internal-token` 且剥离密钥）与 `TenantInternalRpcService`（`alop-tenant:20800`，`batchQueryDirectory` / `createSupportSession` / `revokeSupportSession` / `verifyAdmission`，登记无单一租户头方法豁免），消费端 `DubboIamPlatformAuthorizationAdapter`、`DubboTenantDirectoryClient`、`DubboTenantSupportSessionStore` 支持 `alop.rpc.enabled` 双模平滑回退并经 [IamDubboRpcLoopbackTest.java](../../backend/alop-iam/alop-iam-server/src/test/java/cc/ivera/alop/iam/interfaces/rpc/IamDubboRpcLoopbackTest.java) 真实 HTTP/2 Triple 回环验证；
  - **租户注销 8 域就绪度分组路由 Triple 扇出**：在 `alop-common` 新增统一契约 [TenantTerminationReadinessRpcService.java](../../backend/alop-framework/alop-common/src/main/java/cc/ivera/alop/framework/common/rpc/TenantTerminationReadinessRpcService.java)，由 `agreement` / `billing` / `tax` / `payment` / `finance` / `invoice` / `ap` / `owner-settlement` 8 个业务/资金域按 `group = alop-readiness-<domain>` 暴露 `@DubboService`，`alop-tenant` 新增 [DubboCompositeTenantTerminationReadinessChecker.java](../../backend/alop-tenant/alop-tenant-server/src/main/java/cc/ivera/alop/tenant/infrastructure/security/DubboCompositeTenantTerminationReadinessChecker.java) 基于 Nacos 发现执行零硬编码 URL、fail-closed 8 域聚合校验（[TenantDubboRpcLoopbackTest.java](../../backend/alop-tenant/alop-tenant-server/src/test/java/cc/ivera/alop/tenant/interfaces/rpc/TenantDubboRpcLoopbackTest.java)）；
  - **CRM 与 Operations 只读内部 SDK Triple 化**：新增 `CrmInternalRpcService` + `DubboCrmClient`（`alop-crm:20807`，Customer & Customer-360）与 `OperationsInternalRpcService` + `DubboOperationsClient`（`alop-operations:20817`，工单详情与在途工单），严格保持 `401/403 → INTERNAL_AUTH_FAILED`、传输异常 → `DEPENDENCY_UNAVAILABLE`、仅未命中返回空；
  - **治理中心、前端工作台与上线门禁同步**：[ServiceGovernanceService.java](../../backend/alop-infra/alop-infra-server/src/main/java/cc/ivera/alop/infra/application/service/ServiceGovernanceService.java) 升级为 `interface + group` 精确发现并纳管全部 **18/18** `@DubboService` 提供端，同步更新 [GovernanceConsole.tsx](../../alop-admin-web/src/features/governance/GovernanceConsole.tsx) 复合唯一 `rowKey`、[verify_closed_loops.py](../../scripts/verify_closed_loops.py) 16 端口探测及 [verify_production_readiness.py](../../scripts/verify_production_readiness.py) `18/18` `@DubboService` 与平台豁免静态门禁。

---

## 0.1 Saga 持久化、对账报表与容错演练（✅ 已完成并完成真实故障/Kill 演练）

> 依据：[architecture-baseline.md](../../spec/alop-v7.0/01-architecture/architecture-baseline.md)（`Agreement Sign` / `Tenant Provisioning` / `Tenant Migration` / `Invoice Quota`）与 [ADR-013-refund-finance-reservation.md](../../spec/alop-v7.0/01-architecture/adr/ADR-013-refund-finance-reservation.md)。冻结基线 `spec/alop-v7.0/` 零改动。

### 通用内核与 21/21 服务落地

- **通用框架**：新增 [`alop-spring-boot-starter-saga`](../../backend/alop-framework/alop-spring-boot-starter-saga/pom.xml)（`SagaStore` / `JdbcSagaStore` / `SagaMapper.xml` / `DurableSagaExecutor` / `SagaRecoveryJob` / `SagaRetryPolicy`，零 `SELECT ... FOR UPDATE`、零无类型 `Map`、所有 SQL 显式带 `tenant_id`，`last_error` 超长自动截断至 512 字符，`DurableSagaExecutorTest` **14/14 PASS**）。
- **分批收口（全部 21 个下游服务 + 对账中心）**：

| 批次 | 范围 | 状态 | 关键能力 |
| --- | --- | --- | --- |
| 批次 1 | `alop-payment` + `alop-finance` 退款预留 | ✅ 已完成 | `SUCCESS→CONFIRMED`、`FAILED→RELEASED`、`UNKNOWN→MANUAL_INTERVENTION`（禁盲重试） |
| 批次 2 | `alop-tenant`（开通/迁移/保留）+ `alop-iam` 开通 | ✅ 已完成 | 跨租户开通/迁移/保留持久化与恢复调度 |
| 批次 3 | `alop-agreement` + `alop-reservation` + `alop-billing` | ✅ 已完成 | 签约/资源转移并入内核表，预订提交与账单流转可续传 |
| 批次 4 | `alop-ap`、`alop-owner-settlement`、`alop-invoice`、`alop-tax`、`alop-organization`、`alop-asset` | ✅ 已完成 | 补齐规范要求 [InvoiceQuotaSaga.java](../../backend/alop-invoice/alop-invoice-server/src/main/java/cc/ivera/alop/invoice/application/saga/InvoiceQuotaSaga.java)（预占→签发→确认，失败逆序释放，`UNKNOWN` 停车） |
| 批次 5 | `operations` / `crm` / `file` / `search` / `workflow` / `notification` / `infra` / `integration` | ✅ 已完成 | 8 个观测/恢复类模块全部接入持久化与恢复对账 |
| 收尾 | `alop-finance` 对账中心 Saga 差异报表 + Prometheus 告警 + 管理端面板 | ✅ 已完成 | `GET/POST /api/admin/v1/reconciliation/saga-discrepancies`、`FinanceSagaMetricsPoller`、[prometheus-alerts.yaml](../../deployment/k8s/prometheus-alerts.yaml)、[SagaDiscrepancyPanel.tsx](../../alop-admin-web/src/features/finance/SagaDiscrepancyPanel.tsx) |

### 真实 MySQL 故障注入 IT 与实时 `docker kill` 过期租约演练（2026-12-29）

- **真实 MySQL 8.4 故障注入 IT（`4915007c`）**：新增 [DurableSagaFaultInjectionIT.java](../../backend/alop-finance/alop-finance-server/src/test/java/cc/ivera/alop/finance/application/service/DurableSagaFaultInjectionIT.java) 并纳入 [verify_rabbit_mysql_docker.py](../../scripts/verify_rabbit_mysql_docker.py)（**13/13 IT 类、50/50 PASS**）：
  1. **中段崩溃续传**：Step 1 查单成功落库，Step 2 注入异常进入 `RETRY_WAIT`，`SagaRecoveryJob` 到期续传直接完成 Step 2 且 Step 1 零重跑（`queryCalls == 1`）；
  2. **`UNKNOWN` 停车与对账联动**：支付返回 `UNKNOWN` 立即停车 `MANUAL_INTERVENTION` 且后续调度永不盲重试；对账中心识别 `MANUAL_INTERVENTION` / `UNKNOWN` 步骤 / `REFUND_RESERVATION_SAGA_PARKED`，落库 `CRITICAL` 异常并阻断合同关单门禁；
  3. **租约互斥与过期接管**：存活租约阻止并发 worker 抢占，租约过期后由恢复任务接管（`leaseExpired == 1`）推进至 `COMPLETED` / `CONFIRMED`。
- **实时 `docker kill`（SIGKILL）进程强杀与过期租约接管演练（`6ea47939`，Loop 8 `3/3 PASS`）**：
  - 在 30 容器栈启用 `ALOP_SAGA_RECOVERY_ENABLED=true` 注入 `UNKNOWN` 停车 Saga + 超期 `RESERVED` 退款预留，实测对账中心差异查询/落库/关单拦截与 `alop-finance` `/actuator/prometheus` 指标（`alop_saga_backlog{status="MANUAL_INTERVENTION"}=1.0`、`alop_saga_discrepancy_refund_reservation_unreconciled=1.0`）全部实时就绪；
  - 注入持有过期租约（`killed-worker-before-sigkill`）的 `RUNNING` Saga 后直接对 `alop-local-e2e-alop-finance-1` 执行 **`docker kill` + `docker start`**，重启后 `SagaRecoveryJob` 自动接管过期租约并携带 64 位强 Token 跨服务调用 `alop-payment` `GET /internal/v1/payments/refunds/{refundNo}/status`，将 `saga_instance` 推进至 `COMPLETED`、`refund_amount_reservation` 推进至 `CONFIRMED|150.00`，同时 `UNKNOWN` 停车记录保持 `MANUAL_INTERVENTION|attempt=1|v1` 零误重试。

---

## 0.2 强 Token 内部区（`/internal/**`）全量启用与支付—退款—开票沙箱（✅ 已完成，2026-12-29）

- **内部服务区强 Token 互通修复（`443df432`）**：
  - 升级 [InternalZoneGuardFilter.java](../../backend/alop-framework/alop-spring-boot-starter-security/src/main/java/cc/ivera/alop/framework/security/InternalZoneGuardFilter.java) 与 [InternalTokenVerifier.java](../../backend/alop-framework/alop-spring-boot-starter-security/src/main/java/cc/ivera/alop/framework/security/InternalTokenVerifier.java)：在继续剥离下游原始 `X-Internal-Token` 请求头（防泄露）的同时，为通过常量时间验签的当前请求线程绑定 `ThreadLocal` 已验签上下文并在 `finally` 清理，使 17 个既有控制器级 `InternalTokenVerifier` 校验无缝互通；
  - 重构 `OrganizationInternalController` / `AssetInternalController` / `SupportSessionInternalController` 统一委托 `InternalTokenVerifier`；补齐 10 个内部 HTTP 客户端缺失的 `X-Tenant-Id` 请求头；
  - 在 `alop-payment` 补齐 [PaymentRefundStatusInternalController.java](../../backend/alop-payment/alop-payment-server/src/main/java/cc/ivera/alop/payment/interfaces/internal/PaymentRefundStatusInternalController.java)（`GET /internal/v1/payments/refunds/{refundRequestId}/status`）供 `alop-finance` Saga 跨服务查单；
  - [docker-compose.local.yml](../../deployment/docker-compose/docker-compose.local.yml) 全量 21/21 下游服务接入 `ALOP_INTERNAL_ZONE_ENABLED` 与 `ALOP_INTERNAL_AUTH_TOKEN`、`alop-gateway` 接入 `ALOP_INTERNAL_AUTH_TOKEN`，同时为 `alop-payment` 补齐 RabbitMQ + `ALOP_OUTBOX_RELAY_ENABLED=true`。
- **支付回调本地事务修复（`f81f9bc8`）**：修复 [PaymentLifecycleService.java](../../backend/alop-payment/alop-payment-server/src/main/java/cc/ivera/alop/payment/application/service/PaymentLifecycleService.java) 在 Spring 托管 `SqlSessionFactory` 下回调写 `mq_outbox` 与退款写 `audit_log` 缺少显式本地事务（`autoCommit=false`）的隐患。
- **真实支付—退款—开票沙箱闭环实测（`6ea47939`，Loop 9 `5/5 PASS`）**：
  - 实测全 21 服务开启 `ALOP_INTERNAL_ZONE_ENABLED=true` + 64 位随机强 Token：`30/30` 容器全部 `healthy`，直接请求 `/internal/**` 无 Token / 错 Token 返回 `403 INTERNAL_TOKEN_REQUIRED`、缺 `X-Tenant-Id` 返回 `403 INTERNAL_TENANT_REQUIRED`、合法强 Token + `X-Tenant-Id` 返回 `200`；
  - 端到端跑通：`POST /api/admin/v1/payments`（`¥500`）→ 伪造签名 `403` / 真实 HMAC-SHA256 支付回调 `200 SUCCEEDED` + 幂等重放 → `alop-payment` Outbox → RabbitMQ → `alop-finance` 自动生成 `collection_record` → 核销 `¥500` → 部分退款 `¥100` + HMAC-SHA256 退款回调 `200 SUCCESS` + 强 Token 内部查单 `200 CONFIRMED` → 余款 `¥400` C 端开票（强 Token 同步预占额度）→ 开具蓝票 → `%PDF-1.4` 下载 → 红冲自动释放额度（全量沙箱脏数据自动清理）。

---

## 0.3 工程协作与历史归档索引

- **提交粒度规范**：自 `443df432` 起采用按关注点拆分的原子小提交（安全互通 / MySQL 故障注入 IT / 事务修复 / E2E 演练 / 文档归档），避免跨领域超大提交。
- **历史台账与发版文档**：
  - [archive/PROGRESS-2026-12-deliveries.md](archive/PROGRESS-2026-12-deliveries.md) — 2026-12-26–28 全量交付记录（统一审批、高德地图/POI、多部门 DataScope、RustFS 图库、租金水电规则、续租预挂网/押金结转、工单账单/AP 双向回写、诺诺电票 PDF 与五层对账）。
  - [RELEASE-NOTES-2026-12-29.md](RELEASE-NOTES-2026-12-29.md) — V7.0 阶段性发版说明（Durable Saga + 强 Token 内部区 + Nacos/Sentinel/Dubbo 3 治理体系与生产核对清单）。
  - [RELEASE-NOTES-2026-12-28.md](RELEASE-NOTES-2026-12-28.md) — V7.0 前序业务闭环发版说明。
  - [K8S-BEGINNER-GUIDE.md](../operations/K8S-BEGINNER-GUIDE.md) — Kubernetes 部署与校验指南。

---

## 0.4 生产上线前外部必做门禁

1. 通过 SealedSecrets / External Secrets Operator 替换 `deployment/k8s/secrets.example.yaml` / `external-secrets.example.yaml` 全部 `CHANGE_ME` 占位值，开启生产 `ALOP_INTERNAL_ZONE_ENABLED=true`（≥32 字符强秘钥 + mTLS），并接入真实微信 V3 商户证书、支付宝私钥、诺诺 OAuth 凭据与 RustFS 存储端点。
2. 使用微信开发者工具对 `alop-miniapp/dist/build/mp-weixin` 完成真机联调。
3. 在目标 K8s 集群执行真实部署、mTLS 证书轮换、全链路压测与 Prometheus/Alertmanager 告警联动演练。
