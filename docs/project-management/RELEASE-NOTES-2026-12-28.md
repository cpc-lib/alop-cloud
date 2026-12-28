# ALOP Cloud V7.0 阶段性发版说明与生产上线核对清单（2026-12-28）

> 基线分支：`main`（在 `2026-12-27` 阶段性版本之上增量交付）  
> 冻结规范校验：`git diff --exit-code -- spec/alop-v7.0/` 退出码 `0`（零改动）  
> 核心工程红线：零无类型 `Map`（Mapper/Controller）、零 `SELECT ... FOR UPDATE`、零跨服务直连他库、零跨目录相对导入（`alop-admin-web` / `alop-miniapp`）、零明文秘钥（全部 `CHANGE_ME` 占位）

---

## 一、本阶段核心交付总览

### 1. 租金规则库、水电费率引擎与合同起草联动（`alop-billing` + `alop-admin-web`）
- 新增扩展迁移 `V102__rent_and_utility_pricing_rules.sql`（`rent_pricing_rule` + `utility_tariff_policy_ext`），支持固定月租 / 按面积月租 / 按面积日租、多付款周期、首期免租、复合递增、逾期日违约金宽限期、阶梯水价、峰平谷电价、损耗率与保底费用及可追溯 `calculation_trace`。
- 修复 `BillingMapper.insertUtilityTariffPlan` 漏写 `tariff_name` 与 `BillingService.previewUtilityCharge` 对 `TIME_OF_USE` 误按阶梯计费缺陷，补齐 `billing:utility-tariff:manage`（权限 ID `4061`）。
- 管理端新增 `RentUtilityRuleConsole.tsx`，并在 `AgreementConsole.tsx`「快速起草与签署」与 `DepositSettlementDrawer.tsx` 退租抄表中直连生效规则库。

### 2. 退租预挂网（90 天窗口 + 原租户竞租）、定标成约与续租押金结转/在线补差闭环（`alop-agreement` + `alop-finance` + `alop-payment` + `alop-search` + `alop-asset` + 双端）
- **预挂网与 ES/资产异步投影**：90 天到期窗口内不续租发布预挂网（保留原租户竞租权）→ `agreement.prelisting.published.v1` 点亮 ES/小程序「即将可租」角标；定标或撤回 → `agreement.prelisting.closed.v1` 精准清除角标且保留实景 `coverUrl`；定标后幂等生成新合同草稿并写入冻结列 `agreement.previous_agreement_id`。
- **续租押金提高结转与在线补差**：
  - `FinanceEnterpriseService.carryoverDepositForRenewal` 原子覆盖 3 场景（`INCREASED_TOP_UP` 生成 `AR-DEP-TOPUP-{agreementId}` 补差应收、`UNCHANGED`、`DECREASED_REFUNDABLE` 余款留存原账户 + 跨客户 `409 DEPOSIT_CUSTOMER_MISMATCH`）。
  - `alop-payment` `DEPOSIT_REFUND` 审批出款结果回写 `alop-finance`；`PaymentSucceededConsumer` 消费 `payment.payment.succeeded.v1` 自动完成 `DEPOSIT_TOP_UP` 押金入账（`TOP_UP_REQUIRED → HELD`）与 `Collection → Allocation → Receivable` 核销。
  - 用户端合同详情展示押金托管与补差进度，并一键拉起「安全收银台」在线补差支付（会话级 `Idempotency-Key` 防重单）。

### 3. C 端交接单水电抄表自动加载与在线签字确认闭环（`alop-agreement` + `alop-miniapp`）
- `AppAgreementV1Controller` 新增强类型、严格 IDOR 隔离端点：
  - `GET /api/app/v1/agreements/{agreementId}/handovers` & `GET /api/app/v1/handovers/{handoverId}/items`
  - `POST /api/app/v1/handovers/{handoverId}/confirm`（条件 CAS `IN_PROGRESS/PENDING_CONFIRMATION → COMPLETED` + 同事务写 `audit_log` `HANDOVER_CONFIRMED_BY_TENANT`，非本人 `404`、重复 `409 HANDOVER_ALREADY_COMPLETED`）。
- 用户端 `pages/handover/detail.vue` 自动展示水/电/燃气起止表底、费用合计，支持备注输入、二次确认弹窗与在线签字归档。

### 4. 物业报修报价内部复核门禁、租客拒签/验收评价与 RabbitMQ 站内信自动推送闭环（`alop-common` + `alop-operations` + `alop-notification` + `alop-workflow` + 双端）
- **关键生产隐患修复**：
  - 修复 `HttpWorkflowApprovalAdapter` 内部鉴权请求头为 `X-Internal-Token`（对齐 `InternalTokenVerifier.HEADER_NAME`）。
  - 修复 `OperationsWorkOrderMapper.xml` 在严格 MySQL 8.4 插入工单缺省 `created_at`/`updated_at` 报错隐患。
  - 修复 `WorkOrderBillingDispatchService` 在 Spring 托管 `SqlSessionFactory` 下写 `mq_outbox` 的显式事务边界（`inLocalTransaction`）。
  - 修复 `NotificationServiceConfiguration` 注入 Spring `SqlSessionFactory` 导致消费端共享 `mq_inbox` 连接报 `UnsupportedOperationException` 的生产级缺陷。
- **业务闭环打通**：
  - `alop-operations` 启用 `work-order-quote-approval` 内部复核门禁（未审批拦 `409 QUOTE_APPROVAL_REQUIRED`）；开放 C 端 `POST /charge/reject-quote`（CAS `QUOTED → QUOTE_REJECTED`）与 `POST /verify-and-rate`（1–5 星评分 + CAS `COMPLETED/WAITING_VERIFICATION → CLOSED` + `operation_work_order_log`）。
  - 新增 `OperationsOutboxRelayConfiguration`（Claim-Token Relay）发布 `operations.work_order.quoted.v1` / `operations.work_order.completed.v1` → RabbitMQ `alop.events` → `alop-notification` `BusinessEventNotificationConsumer`（Inbox 幂等）自动落 `notification_message` 驱动用户端消息红点与一键直达详情。
  - 管理端 `WorkOrderBillingDispatchPanel.tsx` 接通实时报价读取、复核状态标签与一键发起内部复核。

### 5. 电子发票 C 端自动关联可开票核销明细闭环 & 双端全量中文化（`alop-finance` + `alop-gateway` + `alop-miniapp` + `alop-admin-web`）
- 严格遵循 V7.0 §6.4（开票依据有效 `payment_allocation`，排除 `DEPOSIT_TOP_UP` 等非应税押金负债）：`AppFinanceV1Controller` 开放 `GET /api/app/v1/finance/invoiceable-allocations`（单库查询 `payment_allocation` 扣减冲正与已预占开票配额，严格按 `actor.userId()` 隔离），`alop-gateway` 同步路由 `/api/app/v1/finance/**`。
- 用户端 `pages/invoice/apply.vue` 自动加载可勾选的已缴核销列表并汇总开票额度；全面清零用户端与管理端残余英文枚举，首页新增「地图找房」入口，消息中心支持「全部已读」与点击直达业务详情。

---

## 二、发版前全量验证矩阵

| 校验项 | 验证命令 / 环境 | 最新实测结果 |
| --- | --- | --- |
| **后端全仓 85 模块单元测试** | `mvn -f backend/pom.xml test -B "-Dmaven.compiler.useIncrementalCompilation=false"` | **85/85 模块 `BUILD SUCCESS`，`997/997 PASS`（`FAIL=0`、`ERR=0`、`SKIP=0`，`01:49 min`）**（增量改动后相关 38 模块 Reactor 二次复测全绿） |
| **真实中间件并发集成测试** | `python scripts/verify_rabbit_mysql_docker.py`（MySQL 8.4 + RabbitMQ 3.13 + Redis 7） | **12 类核心 IT 全部 PASS**（临时容器零残留，`42.5s`） |
| **30 容器实时全链路闭环回归** | `python scripts/verify_closed_loops.py`（`alop-local-e2e` 30/30 healthy） | **`31/31 PASSED, 0 FAILED`**（覆盖安全/DataScope、租金水电规则、预挂网 MQ/ES、押金结转与补差、交接单在线确认、报修复核门禁与 RabbitMQ 站内信推送、C 端可开票核销） |
| **管理端构建** | `npm --prefix alop-admin-web run build` | **PASS（`6.37s`）**，零跨目录相对导入 |
| **用户端双端构建** | `npm --prefix alop-miniapp run build:h5` & `build:mp-weixin` | **PASS（`H5=0 WX=0`）**，零跨目录相对导入 |
| **双端浏览器 UI 与控制台核验** | `5173` 管理端 + `5174` 用户端（390px 移动 / 1440px 桌面） | **0 JS 报错、0 登录后异常 API**（已核验合同、交接单确认、报修报价与 5 星评价、首页、消息、看房、预订、申请开票、审批中心与工单报价面板） |
| **K8s 清单客户端 Dry-Run & 秘钥一致性审计** | `kubectl apply --dry-run=client --validate=false -f deployment/k8s/*.yaml` + Python 全量 YAML 审计 | **11 文件 / 63 资源 / 25 工作负载**全部通过（`services.yaml` 21 StatefulSet + 21 Service `42/42` 绿灯；Probe & Limits 0 缺失；`secrets.example.yaml` 与 `external-secrets.example.yaml` 实现 **28/28 `secretKeyRef` 100% 对齐**，零明文秘钥） |
| **冻结基线与编码红线** | `git diff --exit-code -- spec/alop-v7.0/` & 静态扫描 | **`SPEC_EXIT=0`**、Controller/Mapper 无类型 `Map` **0 命中**、前端相对导入 **0 命中** |

---

## 三、生产上线前核对清单（Go-Live Checklist）

### 1. 基础设施与秘钥治理（必做）
- [ ] 在目标 K8s 集群部署 External Secrets Operator（ESO）与 kube-prometheus-stack CRD，验证 `deployment/k8s/external-secrets.example.yaml` 与 `deployment/k8s/prometheus-alerts.yaml` 服务端 dry-run（`kubectl apply --dry-run=server`）。
- [ ] 在 HashiCorp Vault / KMS 中写入 `alop-runtime-secrets` 全部 **28 项**真实秘钥与 `alop-tenant-direct-certs` 商户私钥证书，严禁保留任何 `CHANGE_ME` 占位。
- [ ] 核对 `alop-iam` 正式 OAuth 小程序登录交换实现（微信 `jscode2session` / 支付宝 `alipay.system.oauth.token`），确认生产环境禁用演示账号与模拟回调秘钥。
- [ ] 为 `alop-payment` / `alop-notification` 外部回调配置真实公网域名 HTTPS + HMAC/RSA2 验签公钥，核实未配置秘钥时严格 fail-closed 返回 `503`。

### 2. 数据迁移与中间件就绪（必做）
- [ ] 对全部业务域库按序执行冻结 `V1..V4` 与扩展 `V100..V105` Flyway 迁移（严禁使用演示种子脚本 `seed_demo_data.py` 写入生产库）。
- [ ] 核实 RabbitMQ 生产集群已创建 `alop.events` TopicExchange 及 Dead-Letter 策略；确认 `alop-asset`、`alop-agreement`、`alop-operations` 开启 `ALOP_OUTBOX_RELAY_ENABLED=true`，`alop-search`、`alop-finance`、`alop-notification`、`alop-asset` 开启对应消费端。
- [ ] 接入生产 Elasticsearch 集群后启用 `ALOP_SEARCH_ES_ENABLED=true` 并执行一次全量房源索引重建；确认 Redis 集群开启密码鉴权供 `alop-infra` 高德地理缓存与限流共享。

### 3. 多端联调与可观测性演练（必做）
- [ ] 使用微信开发者工具导入 `alop-miniapp/dist/build/mp-weixin` 完成真机登录、高德定位/地图找房、安全收银台拉起微信支付与隐私协议审核。
- [ ] 验证 Prometheus 采集全部 22 服务 `/actuator/prometheus`（端口 `48090`）、Zipkin 链路追踪与 `prometheus-alerts.yaml` 告警路由联动（含 `Outbox` 积压、`UNKNOWN` 支付/开票挂起、证书到期 < 30 天告警）。
- [ ] 在预发环境完成 mTLS PKCS12 证书平滑轮换、核心接口压测（预订并发锁、支付回调并发、核销与开票配额并发）及数据库备份恢复演练。
