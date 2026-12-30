# ALOP Cloud V7.0 阶段性发版说明与生产上线核对清单（2026-12-29）

> 基线分支：`main`（在 `2026-12-28` 阶段性版本之上增量交付，聚焦 **Durable Saga 全域持久化**、**强 Token 内部服务区**、**Nacos 注册中心 + Sentinel 三层流控熔断 + Apache Dubbo 3 Triple RPC 治理体系** 与 **微服务治理控制台**）  
> 冻结规范校验：`git diff --exit-code -- spec/alop-v7.0/` 退出码 `0`（零改动）  
> 核心工程红线：零无类型 `Map`（Mapper/Controller/RPC）、零 `SELECT ... FOR UPDATE`、零跨服务直连他库、零 `UNKNOWN` 盲目重试（Dubbo 消费端 `retries=0`）、零跨目录相对导入（`alop-admin-web` / `alop-miniapp`）、零明文秘钥入库或入 Nacos（全部 `CHANGE_ME*` 占位）

---

## 一、本阶段核心交付总览

### 1. Durable Saga 持久化内核、21/21 服务收口与真实故障 / SIGKILL 演练（`8b49b814` → `6ea47939`）
- **通用内核**：新增 `alop-spring-boot-starter-saga`（`SagaStore` / `JdbcSagaStore` / `SagaMapper.xml` / `DurableSagaExecutor` / `SagaRecoveryJob` / `SagaRetryPolicy`），采用乐观版本 + 租约接管，零悲观锁、零无类型 `Map`、全 SQL 显式 `tenant_id` 隔离，`last_error` 自动截断至 512 字符（`DurableSagaExecutorTest` **14/14 PASS**）。
- **21 个下游服务全量落地**：覆盖 `alop-payment` / `alop-finance` 退款预留、`alop-tenant` / `alop-iam` 租户开通迁移、`alop-agreement` / `alop-reservation` / `alop-billing` 签约与预订、`alop-invoice` 按 §0.0.4 补齐 `InvoiceQuotaSaga`（预占→签发→确认，失败逆序释放，`UNKNOWN` 停车）以及其余 13 个业务与支撑模块。
- **对账中心 Saga 差异闭环**：`alop-finance` 新增 `GET/POST /api/admin/v1/reconciliation/saga-discrepancies`、`FinanceSagaMetricsPoller`（`/actuator/prometheus` 指标）、K8s 告警规则与管理端 `SagaDiscrepancyPanel.tsx`。
- **真实故障注入与强杀演练**：
  - `DurableSagaFaultInjectionIT` 纳入 `scripts/verify_rabbit_mysql_docker.py`（真实 MySQL 8.4 + RabbitMQ 3.13 + Redis 7，**13/13 IT 类 / 50/50 PASS**）：验证中段崩溃续传（Step 1 零重跑）、`UNKNOWN` 永久停车并阻断关单门禁、存活租约互斥与过期租约接管；
  - 实时 32 容器栈对 `alop-finance` 执行 `docker kill`（SIGKILL）→ 重启后自动接管过期租约并跨服务回查 `alop-payment` 推进至 `COMPLETED` / `CONFIRMED`，同时 `UNKNOWN` 停车记录保持零误重试。

### 2. 强 Token 内部服务区（`/internal/**`）全量启用与真实支付—退款—开票沙箱（`443df432` → `6ea47939`）
- 升级 `InternalZoneGuardFilter` 与 `InternalTokenVerifier`：在剥离下游请求头 `X-Internal-Token` 防泄露的同时绑定线程安全已验签上下文，与 17 个控制器级校验无缝互通；补齐 10 个内部 HTTP 客户端的 `X-Tenant-Id` 传递及 `alop-payment` 退款内部查单端点。
- 修复 `PaymentLifecycleService` 在 Spring 托管 `SqlSessionFactory` 下回调写 `mq_outbox` 与退款写 `audit_log` 缺少显式本地事务边界的隐患。
- 全 21 下游服务默认启用 `ALOP_INTERNAL_ZONE_ENABLED=true` + 64 位随机强 Token 实测：缺失/错误 Token 或缺失 `X-Tenant-Id` 均严格返回 `403`，端到端跑通支付创建 → HMAC-SHA256 回调与幂等重放 → RabbitMQ 自动入账核销 → 部分退款与强 Token 内部查单 → 余额 C 端开票（同步预占额度）→ `%PDF-1.4` 下载 → 红冲释放额度。

### 3. Nacos 注册中心 + Sentinel 三层治理 + Apache Dubbo 3 Triple RPC（`0523eef6` → `c2075a27`）
- **BOM 与框架 Starter**：
  - `alop-dependencies/pom.xml` 对齐 `Spring Boot 3.5.0`、`Spring Cloud 2025.0.0`、`Spring Cloud Alibaba 2025.0.0.0`（Nacos Client `3.0.3` / Sentinel `1.8.9`）与 `Apache Dubbo 3.3.8` Triple（显式声明 Dubbo 制品 + `fastjson2:2.0.58`，消除 `dubbo-bom:3.3.8` 与 Spring Boot `prometheus-metrics-bom:1.3.6` 冲突）；
  - 新增 `alop-spring-boot-starter-sentinel`（Web MVC `BlockExceptionHandler` 统一返回 `429 RATE_LIMITED` / `503 SERVICE_DEGRADED` + `alop_sentinel_blocked_total` 指标）；
  - 新增 `alop-spring-boot-starter-rpc`（消费端/提供端强 Token 与正整数 `x-tenant-id` 鉴权过滤器 + 剥离秘钥头 + `traceId` MDC 透传 + `AlopDubboSentinelFallback` fail-closed，全消费端强约束 `retries=0`）。
- **网关 `lb://` + Sentinel WebFlux 治理**：`alop-gateway` 新增 `application-nacos.yml` 与 `GatewaySentinelBlockRequestHandler`（保留 `iam-client` HTTPS mTLS SSL bundle 支撑 `lb://alop-iam` / `lb://alop-tenant`，网关全套单测 **43/43 PASS**）。
- **6 大核心跨服务链路迁移 Dubbo 3 Triple（双模式平滑回退）**：
  - `OrganizationDataScopeRpcService`（`alop-organization:20802`）
  - `WorkflowApprovalRpcService`（`alop-workflow:20804`，通过共享 `DubboWorkflowApprovalAdapter` 统一接入 `operations` / `agreement` / `finance` / `payment` 全部审批门禁）
  - `AssetReservationVerifyRpcService`（`alop-asset:20805`）
  - `ReservationCommitRpcService`（`alop-reservation:20806`）
  - `PaymentInternalRpcService`（`alop-payment:20811`，严守无 `markPaymentSuccess`，降级/超时恒映射 `UNKNOWN`）
  - `FinanceInternalRpcService`（`alop-finance:20812`，含 `RefundReservationSaga` 退款预留三阶段调用）
- **显式 `alop` 命名空间与冷启动加固**：全量 23 份 YAML、Compose（`?namespace=alop`）、K8s `configmap-common.yaml`、`seed_nacos_sentinel_rules.py` 统一使用显式命名空间 `alop`，根除 Nacos Client 3.0.3 与 Server 2.5.1 在默认 `public`/空串命名空间下的轮询风暴（稳态 QPS 降至 `0`）并保障网关动态限流毫秒级热推送；加固 24 项 Compose 健康检查、补全冷启动扩展 SQL 与零依赖 AWS SigV4 RustFS 公开房源图灌数器。

### 4. 微服务治理与流控控制台 + K8s/Prometheus 生产对齐（`84a63fc4` → 当前提交）
- **后端（`alop-infra`）**：
  - `GET /api/admin/v1/infra/governance/snapshot` & `/sentinel-rules`（`@RequirePermission("audit:view")`）：实时聚合 Nacos `alop` 服务实例/mTLS 拓扑、6 大 Dubbo 3 契约、13 条 Sentinel JSON 规则与 `alop-gateway` Prometheus 实时拦截计数 `alop_sentinel_gateway_blocked_total`（自带敏感词脱敏与 fail-closed 降级）；
  - `PUT /api/admin/v1/infra/governance/sentinel-rules/{dataId}`（`@RequirePermission("tenant:role:manage")`）：严格 5 份 `dataId` 白名单 + 数值边界与敏感字段校验 → 热推 Nacos `alop/ALOP_SENTINEL_GROUP` → 同事务写入不可变 `AuditCategory.SECURITY` 审计日志；
  - `GET /api/admin/v1/infra/governance/audit-logs`（`@RequirePermission("audit:view")`）：返回按时间倒序的不可变 `SECURITY / SENTINEL_RULE` 治理变更审计记录。
- **前端（`alop-admin-web`）**：在「组织与治理 / 微服务治理」交付 `GovernanceConsole.tsx`（含 4 大视图：**服务与 mTLS 拓扑**、**Dubbo 3 RPC 契约**、**Sentinel 动态规则（含受控阈值热调弹窗与 JSON 抽屉）**、**变更审计**，全部列宽防折行与 `scroll={{ x: 'max-content' }}`）。
- **K8s 与告警对齐**：`deployment/k8s/nacos-sentinel.yaml`、`configmap-common.yaml`（`ALOP_NACOS_NAMESPACE=alop`）、21 服务 `StatefulSet` `dubbo-tri` 端口（`20800..20820`）、`alop-infra` `ALOP_GOVERNANCE_GATEWAY_ACTUATOR_URL` 与 `prometheus-alerts.yaml` 完整 4 项治理告警（`AlopGatewaySentinelBlockSpike` / `AlopServiceSentinelBlockSpike` / `AlopDubboRpcDegradeSpike` / `AlopDubboRpcAuthRejected`）。

### 5. 三大次级业务域跨服务全闭环补齐（Loop 11–13）与真实 MySQL 8.4 缺陷修复
- **业主托管分成双向闭环（Loop 11）**：打通 `alop-owner-settlement`（审批写 `owner-settlement.statement.approved.v1` Outbox）→ RabbitMQ → `alop-ap`（Inbox 自动生成 `AP-OSB-*`）→ Dubbo 3 Triple → `alop-payment`（新增 `POST /api/admin/v1/withdraws/{id}/confirm-bank-receipt` SoD 双人银行回单确认并写 `payment.withdraw.succeeded.v1` Outbox）→ RabbitMQ → `alop-ap`（批量核销 `PAID` + `payout_order` 回执并写 `ap.payout.completed.v1`）→ RabbitMQ → `alop-owner-settlement`（批次自动置为 `SETTLED`）。
- **预售与产权销售全生命周期闭环（Loop 12）**：`SalePresaleV1Controller` 补全定金确认、里程碑查询/结清、按揭放款、佣金计提/生效 6 项端点，端到端贯通 `alop-agreement` → `alop-billing`（`SBILL-*` + 3% 面积补差账单）、`alop-ap`（`AP-COM-*` 佣金应付）、`alop-asset`（5-Gate 过户落 `SOLD` + `asset.resource.sold.v1`）、C 端 `/api/app/v1/sales/progress` IDOR 隔离及 SoD 退房双人复核。
- **供应商多单批量请款与完整出款回执闭环（Loop 13）**：验证强 Token `/internal/ap/v1/operations/payables`、跨供应商混拼拦 `400`、多笔应付合并请款经 Dubbo 3 桥接 `alop-payment` 双人回单确认后，自动反向批量核销全部应付单并落 `payout_order` 回执与 `audit_log`；同步修复全仓 9 处 MySQL `UPDATE ... SET` 从左到右求值状态缺陷（`ApMapper` / `SalePresaleMapper` / `FinanceMapper`）与 5 个服务的 Spring `SqlSessionFactory` 显式本地事务边界缺陷。
- **管理端 / 小程序 UI 对齐与静态上线门禁**：管理端补齐出款「登记回单（SoD 双人复核）」弹窗、应付多选批量请款与请款单/业主结算批次台账（同步修复 `approveSettlement` `?version=` 传参）、预售里程碑结清/按揭放款/渠道佣金生效；小程序补齐 `NOT_SUBMITTED`/`REJECTED`/`REVOKED` 备案中文状态；新增 `scripts/verify_production_readiness.py` 固化冻结规范、K8s `36/36` Secret 双向对齐、Nacos 规则、前端 `@/` 导入、Mapper XML 安全审计与全仓 `75/75` RBAC 权限种子对账。
- **非资金辅助域深度闭环加固（Loop 14–17）与平台级契约修复**：
  - `alop-crm` 修复 `convertLead` 原子 CAS 转化并补齐商机阶段推进（含 `opportunity_stage_history`）、带看完成与网关路由；
  - `alop-operations` 在 Compose / K8s 全环境开启 `ALOP_OPERATIONS_HR_LEAVE_APPROVAL_GATE_ENABLED=true` 贯通 Dubbo 3 请假审批流与 SoD 拦截；
  - `alop-integration` 补齐任务创建及导入/导出列表与完结闭环（关联 `alop-file` 真实 RustFS `fileId`），并修复 `InternalIntegrationStatusController` 在 `/internal/**` 区解析 `X-Tenant-Id` 的缺陷；`alop-notification` 支持定向 `recipientRefId` 站内信入队；
  - 修复 `IntegrationFileConsole` / `ResourceMediaStudio` / `NotificationTenantConsole` 4 处前后端字段/枚举契约缺陷；补齐 `seed_demo_data.py` 22 项缺失权限（`75/75` 全覆盖）与 `alop-assets` 私有桶；`verify_closed_loops.py` 扩充至 **17 大闭环 / 75 项断言** 并在 32 容器实机跑通 **`75/75 PASSED, 0 FAILED`**。

### 6. 生产集群高可用部署、mTLS 轮换、真机发布预检与压测演练（含 P0 事务缺陷根治）
- **K8s 生产高可用 Overlay 与基础清单修复**：修复 `cronjobs.yaml` 3 项定时任务认证头（`X-Internal-Token` + `X-Tenant-Id`）与 `gateway-deployment.yaml` mTLS PKCS12 证书挂载；新增 `deployment/k8s/kustomization.yaml` 与 `deployment/k8s-overlays/prod-ha/`（3 节点外置 MySQL Nacos 集群、8 项 PDB、2 项零信任 NetworkPolicy、开启强 Token 内部区与 Nacos/Sentinel/Dubbo 3），通过真实 Kubernetes `v1.37.0` 服务端 Dry-Run（`72` 对象全通过，`secret_parity=38/38`）。
- **零停机三阶段 mTLS 证书轮换与小程序真机预检**：交付 `scripts/rotate_mtls_certs.py`（JDK 21 真实 TLS 1.3 三阶段双向握手 + 实机 K8s Secret 4 阶段轮换全通）；补齐小程序隐私与定位声明并将 `mp-weixin` 主包体由 `4,586.7 KB` 优化至 **`864.4 KB / 2,048 KB`**，交付 `scripts/verify_miniapp_release.py`（零内网地址泄露）。
- **5 场景实机压测与框架级 P0 `AlopTransactionFactory` 根治**：交付 `scripts/run_load_and_resilience_drill.py` 并在首轮 12 并发 CAS 竞态压测中捕获 `SpringManagedTransactionFactory` 忽略 `openSession(false)` 导致真实 MySQL 8.4 双重预订的框架级缺陷；在 `alop-spring-boot-starter-mybatis` 新增 `AlopTransactionFactory` 统一覆盖全部 21 个服务（36+ 调用点），重打 22 个 Fat JAR 后复测全绿。

### 7. 全仓 53 项（15 P0 / 24 P1 / 14 P2）无锁并发缺陷系统性清零与 8 场景实机压测（2026-12-30）
- **零悲观锁全域加固**：在严守零 `FOR UPDATE`、零改 `spec/alop-v7.0/`、零无类型 `Map` 红线下，清零框架 Starter（Durable Saga 原子抢占与 `claim_token` 围栏、Gateway EventLoop MDC 隔离、`OutboxRelay`/`IdempotencyGuard`/`AlopRpcSecurityContext`）、资金与账务域（`payment_allocation` 原子开票/退款双预占计数器、押金余额预占、支付 `NOT NULL` 唯一键防跨单重复入账、父行有序 CAS 防超额退款与 AP 超额请款、回调 `503` 释放防重放 Nonce、消除 `SnowflakeIdGenerator` 重复 workerId）、组织/IAM/基础设施（单事务密钥轮换、角色版本 CAS、Redis Lua 原子登录限流与月度地理配额、单飞缓存防击穿、Nacos `casMd5`、多部门替换零死锁 `membership_dept_guard`）及资产/运维/审批流/通知/合同/文件/CRM/预订全部 53 项并发隐患，新增 8 份扩展迁移 DDL 并完整接入初始化与 Docker IT。
- **扩展实机压测与真实 MySQL 8.4 IT 验证**：新增真实 MySQL 8.4 跨发票/退款额度互斥、Durable Saga 8 线程并发围栏、支付跨单重号/12 并发退款压测（**13/13 IT 类 / 53/53 PASS**）；32 容器实机压测扩充至 **8 场景（A–H）** 并全绿（预订 CAS `1` 胜 / `11` `409`、AP 请款 CAS `1` 胜 / `11` `409`、组织多部门替换 `12/12 200` 零死锁严格 1 主部门、Gateway `X-Trace-Id` `100/100` 零串号 `480.6 RPS`、Sentinel `429=55` / Prometheus `0→55` / 恢复 `50/50`），17 大全业务闭环复核 **`75/75 PASSED, 0 FAILED`**。完整实测手册见 [PRODUCTION-DEPLOYMENT-AND-DRILL-RUNBOOK.md](../operations/PRODUCTION-DEPLOYMENT-AND-DRILL-RUNBOOK.md)。

---

## 二、发版前全量验证矩阵

| 校验项 | 验证命令 / 环境 | 最新实测结果 |
| --- | --- | --- |
| **后端全仓 88 模块打包与单测** | `mvn -f backend/pom.xml clean package "-Dmaven.compiler.useIncrementalCompilation=false" -B` | **88/88 模块 `BUILD SUCCESS`，`22/22` Fat JAR，`1,106/1,106 PASS`（43 个测试子模块，`0 Failures / 0 Errors / 0 Skipped`）** |
| **真实中间件并发与故障注入 IT** | `python scripts/verify_rabbit_mysql_docker.py`（MySQL 8.4 + RabbitMQ 3.13 + Redis 7） | **13/13 IT 类 / `53/53 PASS`**（`31.47s`，含跨发票/退款额度互斥、Durable Saga 并发围栏与支付防重入账/防超额退款压测，临时容器零残留） |
| **生产集群 Dry-Run、mTLS 轮换与压测演练** | `kubectl kustomize deployment/k8s-overlays/prod-ha \| kubectl apply --dry-run=server -f -` + `rotate_mtls_certs.py --k8s-drill` + `run_load_and_resilience_drill.py` | **K8s `v1.37.0` `72` 对象通过；mTLS 3 阶段 TLS 1.3 + Secret 轮换全通；32 容器 8 场景（A–H）压测/CAS（预订 `1/11`、AP `1/11`、组织替换 `12/12` 零死锁、Trace 隔离 `100/100`）/Sentinel（`429=55`，Prom `0→55`，恢复 `50/50`）全部 PASS** |
| **32 容器空库冷启动 17 大全链路闭环** | `start_local_stack.py --skip-build --nacos-rpc` → `seed_demo_data.py` → `verify_closed_loops.py --nacos-url http://127.0.0.1:8848` | **32/32 容器 healthy，SUMMARY: `75/75 PASSED, 0 FAILED`**（L1–L17 全绿：覆盖全部 22 微服务，含 L11 业主托管分成 3/3、L12 预售认购过户 6/6、L13 供应商批量付款回执 2/2、**L14 CRM 3/3**、**L15 HR 请假审批与运维 SLA 3/3**、**L16 真实 RustFS SigV4 与集成任务 2/2**、**L17 通知多通道与 HMAC 防重放 2/2**） |
| **三端前端生产构建与小程序发布审计** | `alop-admin-web` + `alop-miniapp` (`build:h5` & `verify_miniapp_release.py`) | **3/3 全部 PASS**，微信小程序包 **`864.4 KB / 2,048 KB`**（29 页 / 4 Tab、隐私定位合规、零内网泄露）、零跨目录相对导入 |
| **双端真机浏览器 E2E 核验** | `5173` 管理端（含微服务治理控制台 22 服务 / 6 契约 / 13 规则）+ `5174` 用户端 H5 | **0 控制台报错、0 异常 5xx**，实景房源图正常渲染 |
| **上线前静态门禁（K8s / Nacos / RBAC / 红线审计）** | `python scripts/verify_production_readiness.py` | **`GO_LIVE_GATE: ALL CHECKS PASSED`**：`SPEC_EXIT=0`、`k8s_docs=80`、`dubbo_ports=21/21`、`nacos_ns=alop`、`gov_alerts=4/4`、`secret_parity=38/38`、HR/报价审批门禁双开、`RBAC 75/75` 全覆盖、5 份 Nacos JSON 零密文、前端 0 相对导入、Mapper XML 0 悲观锁 / 0 `Map resultType` / 0 MySQL `SET` 求值隐患 |
| **冻结基线与代码门禁** | `git diff --exit-code -- spec/alop-v7.0/` | **`SPEC_EXIT=0`** |

---

## 三、生产上线前外部必做门禁（Go-Live Checklist）

1. **秘钥与外部凭据替换**：通过 SealedSecrets / External Secrets Operator 替换 `deployment/k8s/secrets.example.yaml` 与 `external-secrets.example.yaml` 全部 `CHANGE_ME*` 占位值；开启 `ALOP_INTERNAL_ZONE_ENABLED=true`（≥32 字符强随机 `ALOP_INTERNAL_AUTH_TOKEN` + mTLS）；接入真实微信小程序 OAuth 登录、微信 V3 / 支付宝证书、诺诺电票凭据、高德 Key 与 RustFS/OSS 生产端点。
2. **Nacos 生产集群与规则初始化**：生产部署 3 节点 Nacos 集群 + 外置 MySQL 持久化（替代本地 standalone），开启 Nacos 鉴权并在集群首次建库后执行 `python scripts/seed_nacos_sentinel_rules.py --nacos-url <prod-nacos> --namespace alop` 仅发布非密文流控/熔断 JSON。
3. **微信小程序真机联调**：使用微信开发者工具导入 `alop-miniapp/dist/build/mp-weixin` 完成真机登录、定位找房、安全收银台拉起与隐私协议审核。
4. **K8s 集群部署、压测与告警演练**：在目标集群执行 `kubectl apply --dry-run=server`，完成 mTLS 证书平滑轮换、核心业务与 Sentinel 限流/降级压测、Prometheus + Alertmanager 告警路由（含 `alop.governance.sentinel_rpc` 4 项与 `Saga` 差异告警）以及数据库备份恢复演练。
