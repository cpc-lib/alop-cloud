# ALOP Cloud V7.0 生产集群部署与真机/压测演练手册

> 适用基线：`main`（冻结业务基线 `spec/alop-v7.0/` 零改动，`git diff --exit-code -- spec/alop-v7.0/` 退出码 `0`）  
> 关联台账：[PROGRESS.md](../project-management/PROGRESS.md) · 阶段发版说明：[RELEASE-NOTES-2026-12-29.md](../project-management/RELEASE-NOTES-2026-12-29.md) · 入门说明：[K8S-BEGINNER-GUIDE.md](K8S-BEGINNER-GUIDE.md)

---

## 一、生产高可用 Kubernetes 部署拓扑（Kustomize `prod-ha` Overlay）

基础清单位于 [deployment/k8s/kustomization.yaml](../../deployment/k8s/kustomization.yaml)，生产高可用叠加层位于 [deployment/k8s-overlays/prod-ha/kustomization.yaml](../../deployment/k8s-overlays/prod-ha/kustomization.yaml)，面向生产环境完成 4 项关键加固：

1. **3 节点 Nacos 集群 + 外置 MySQL 持久化**（[patch-nacos-ha.yaml](../../deployment/k8s-overlays/prod-ha/patch-nacos-ha.yaml)）：`replicas: 3`、`MODE=cluster`、`SPRING_DATASOURCE_PLATFORM=mysql`（`alop_nacos` 库，`useSSL=true&requireSSL=true`），账号密码通过 `alop-runtime-secrets` 的 `NACOS_MYSQL_USER` / `NACOS_MYSQL_PASSWORD`（`CHANGE_ME` 占位）注入，节点反亲和分散调度。
2. **治理与强 Token 内部区全开**（[patch-configmap-prod-ha.yaml](../../deployment/k8s-overlays/prod-ha/patch-configmap-prod-ha.yaml)）：启用 `ALOP_INTERNAL_ZONE_ENABLED=true`、`SPRING_CLOUD_DISCOVERY_ENABLED=true`、`ALOP_SENTINEL_ENABLED=true`、`ALOP_RPC_ENABLED=true`，显式绑定 Nacos 命名空间 `alop` 与 `nacos-headless` 集群地址。
3. **高可用中断预算（8 项 PDB）**（[pdb.yaml](../../deployment/k8s-overlays/prod-ha/pdb.yaml)）：为 `nacos`（`minAvailable: 2`）以及 `alop-gateway` / `alop-iam` / `alop-tenant` / `alop-payment` / `alop-finance` / `alop-agreement` / `alop-billing`（`minAvailable: 1`）提供滚动升级与证书轮换零中断护栏。
4. **零信任网络隔离（2 项 NetworkPolicy）**（[networkpolicy.yaml](../../deployment/k8s-overlays/prod-ha/networkpolicy.yaml)）：
   - `alop-governance-plane-isolation`：限制 `nacos`（8848/9848/9849）、`sentinel-dashboard`（8858）、`zipkin`（9411）仅允许 `alop-cloud` 命名空间内访问；
   - `alop-internal-rpc-and-service-isolation`：限制 21 个下游业务服务的 HTTP 业务/内部端口（48100–48120）与 Dubbo 3 Triple 端口（20800–20820）仅允许同命名空间内部互通，仅允许 `monitoring` 命名空间抓取 `48090` 管理端口。
5. **基础清单缺陷修复**：
   - [deployment/k8s/cronjobs.yaml](../../deployment/k8s/cronjobs.yaml)：将全部 3 个定时任务（`alop-reconciliation-daily`、`alop-five-layer-check-daily`、`alop-cert-expiry-scan-daily`）由错误请求头 `X-Internal-Auth-Token` 修正为 `InternalZoneGuardFilter` 要求的 `X-Internal-Token`，并补齐必需的 `X-Tenant-Id: ${ALOP_CRON_TENANT_ID}`；
   - [deployment/k8s/gateway-deployment.yaml](../../deployment/k8s/gateway-deployment.yaml)：挂载 `alop-mtls-certs` 卷至 `/certs`，注入 `ALOP_MTLS_STORE_PASSWORD`（`secretKeyRef`）与 `iam-client` PKCS12 SSL Bundle，保障 `lb://alop-iam` 与 `lb://alop-tenant` 生产 mTLS 连通。

### 标准生产部署与预检命令

```bash
# 1. 上线前静态门禁（冻结规范、82 份 K8s 对象、21/21 内部 Token & WORKER_ID 步长、11/11 Redis、10/10 定时任务锁、38/38 Secret、75/75 RBAC、Nacos 零密文）
python scripts/verify_production_readiness.py

# 2. 目标集群服务端 Dry-Run 校验（真实 APIServer Schema / Admission 校验）
kubectl apply -f deployment/k8s/namespace.yaml
kubectl kustomize deployment/k8s-overlays/prod-ha | kubectl apply --dry-run=server -f -

# 3. 通过 External Secrets Operator / SealedSecrets 注入 alop-runtime-secrets（严禁直接提交明文）
kubectl apply -f deployment/k8s/external-secrets.example.yaml   # 替换为集群真实 ClusterSecretStore

# 4. 正式应用生产高可用拓扑并初始化 Nacos 非密文 Sentinel 规则
kubectl apply -k deployment/k8s-overlays/prod-ha
python scripts/seed_nacos_sentinel_rules.py --nacos-url https://<nacos-internal>:8848 --namespace alop
```

**实机集群 Dry-Run 实测记录（Kubernetes `v1.37.0` / `docker-desktop`）**：
- `python scripts/verify_production_readiness.py` → **`GO_LIVE_GATE: ALL CHECKS PASSED`**（`SPEC_EXIT=0`，`docs=82`，`dubbo_ports=21/21`，`internal_tokens=21/21`，`redis_mounts=11/11`，`outbox_relays=9/9`，`saga_recovery=true`，`cb_replay=3/3(redis+ts)`，`jobs=10/10`，`worker_strides=21/21(>=32)`，`nacos_ns=alop`，`gov_alerts=4/4`，`secret_parity=38/38`，`RBAC 75/75`）；
- `kubectl kustomize deployment/k8s-overlays/prod-ha | kubectl apply --dry-run=server -f -` → **`72` 个资源对象全部服务端校验通过（退出码 `0`）**，临时命名空间演练后已清理。

---

## 二、零停机三阶段 mTLS 证书轮换演练 SOP

脚本入口：[scripts/rotate_mtls_certs.py](../../scripts/rotate_mtls_certs.py)（基于 JDK 21 `keytool` + 真实 TLS 1.3 `SSLServerSocket`/`SSLSocket` 双向校验，并支持 `--k8s-drill` 实机 K8s Secret 4 阶段轮换）。

| 阶段 | 证书仓状态（`alop-mtls-certs` Secret） | 滚动动作 | 双向握手预期（实测结果） |
| --- | --- | --- | --- |
| **Phase 1（初始态）** | `truststore = CA-1`，所有服务端/客户端持有 `Gen-1` | 基线运行 | `Gen-1 Server ↔ Gen-1 Client`：**TLS 1.3 PASS** |
| **Phase 2A（双 CA 信任扩充）** | `truststore = CA-1 + CA-2`（Leaf 保持 `Gen-1`） | 滚动重启 `gateway` / `iam` / `tenant` 及全部下游 Pod | 全集群开始同时信任新旧 CA，零连接中断 |
| **Phase 2B（Leaf 平滑换发）** | 服务端/客户端换发 `Gen-2` Leaf，`truststore = CA-1 + CA-2` | 分批滚动更新（受 8 项 PDB 护栏保护） | `Gen-1 ↔ Gen-2`：**PASS**；`Gen-2 ↔ Gen-1`：**PASS**；`Gen-2 ↔ Gen-2`：**PASS** |
| **Phase 3（吊销旧 CA）** | `truststore = CA-2`（移除 `CA-1`） | 最后一轮滚动重启并确认所有 Pod 均持有 `Gen-2` | `Gen-2 ↔ Gen-2`：**PASS**；`Gen-1 Client → Gen-2 Server`：**REJECTED (`SSLHandshakeException`, fail-closed)** |

**实机演练结果**：
- 运行 `python scripts/rotate_mtls_certs.py --k8s-drill` → **`MTLS_ROTATION_DRILL: ALL PHASES PASSED`**；
- 真实 TLS 1.3 双向握手矩阵全部命中预期，并在隔离命名空间 `alop-mtls-drill` 内完成 `alop-mtls-certs` Secret 4 阶段创建/覆盖更新，演练结束后临时命名空间与证书目录自动清理。

---

## 三、微信小程序真机发布预检与包体优化

脚本入口：[scripts/verify_miniapp_release.py](../../scripts/verify_miniapp_release.py)。

### 已落地的发版加固
- [alop-miniapp/src/manifest.json](../../alop-miniapp/src/manifest.json)：补齐微信审核强制字段 `__usePrivacyCheck__: true`、`permission.scope.userLocation.desc`、`requiredPrivateInfos: ["getLocation"]` 以及 `es6: true` / `minified: true`；
- 静态资源瘦身：移除小程序未引用的管理端登录头图 `admin-login-hero.jpg`（679 KB），并对 `alop-miniapp/src/static/images/` 下 5 张房源实景大图执行等比缩放（最大宽 960px、渐进式 JPEG q=80），主包体由 **`4,586.7 KB`（超限 2.24 倍）降至 `864.4 KB / 2,048 KB`**（仅占上限 `42.2%`）。

### 真机发版审计实测结果

```powershell
python scripts/verify_miniapp_release.py --prod-api-url https://app.alop.example.com
```

- **包体预算**：**`864.4 KB / 2,048 KB`**（187 个产物文件；最大 5 个文件：`common/vendor.js` 142.7 KB、`listing-shop.jpg` 105.3 KB、`listing-apartment.jpg` 81.5 KB、`miniapp-hero-loft.jpg` 77.1 KB、`listing-office.jpg` 75.0 KB）；
- **页面与底栏完整度**：`29` 个页面、`4` 个 TabBar 路由全部磁盘核验存在；
- **隐私与定位合规**：`__usePrivacyCheck__=True`、`requiredPrivateInfos=['getLocation']`；
- **生产域名洁净度**：产物内 `0` 处 `127.0.0.1:48080` / `localhost:48080` 泄露，正确内嵌 HTTPS 生产基址；
- **最终结论**：**`MINIAPP_RELEASE_AUDIT: ALL CHECKS PASSED`**（同步确认 `npm --prefix alop-miniapp run build:h5` 编译通过）。

### 外部微信生态上线必做清单
1. 在微信公众平台配置正式 `mp-weixin.appid`，并将生产 HTTPS 网关域名加入 `request合法域名`、RustFS/OSS 生产域名加入 `downloadFile合法域名` 与 `uploadFile合法域名`；
2. 替换 `alop-iam` 小程序 OAuth 登录交换适配器为微信官方 `jscode2session` 真实实现并注入 `WECHAT_MINIAPP_APPID` / `WECHAT_MINIAPP_SECRET`；
3. 使用微信开发者工具导入 `alop-miniapp/dist/build/mp-weixin` 完成 iOS / Android 真机扫码联调（登录、地图找房定位弹窗、隐私弹窗、账单收银台、电子发票 PDF 下载与交接单在线确认）。

---

## 四、32 容器全栈 8 场景压测、高并发 CAS 竞态与 Sentinel 限流演练

脚本入口：[scripts/run_load_and_resilience_drill.py](../../scripts/run_load_and_resilience_drill.py)。

### 压测中捕获并根除的框架级 P0 并发缺陷（`AlopTransactionFactory`）
- **故障现象**：首轮 12 并发线程同时抢占 `resource_unit_id=9006` 同一时段排期（Scenario C）时，真实 MySQL 8.4 出现 **`{200: 2, 409: 10}` 双重预订**；
- **根因定位**：MyBatis-Spring 默认 `SpringManagedTransactionFactory.newTransaction(ds, level, autoCommit)` 完全忽略 `autoCommit=false` 参数；在非 Spring `@Transactional` 上下文中调用 `sqlSessionFactory.openSession(false)` 时连接仍处于 `autoCommit=true`，导致 `bumpGuardVersionCas` 执行后立即自动提交并释放 InnoDB 行锁，并发线程在 `insertOccupancy` 落库前绕过冲突检测。全仓扫描确认 **21 个服务共有 36+ 处 `openSession(false)` 调用点**受此影响；
- **根治方案**：在 `alop-spring-boot-starter-mybatis` 新增 [AlopTransactionFactory.java](../../backend/alop-framework/alop-spring-boot-starter-mybatis/src/main/java/cc/ivera/alop/framework/mybatis/AlopTransactionFactory.java) 并通过 [AlopMybatisPlusAutoConfiguration.java](../../backend/alop-framework/alop-spring-boot-starter-mybatis/src/main/java/cc/ivera/alop/framework/mybatis/AlopMybatisPlusAutoConfiguration.java) 的 `SqlSessionFactoryBeanCustomizer` 统一装配：
  - 处于 Spring `@Transactional` 或 `openSession(true)` 时保持委托 `SpringManagedTransactionFactory` 不变；
  - 非 Spring 事务下显式调用 `openSession(false)` 时返回真实 `autoCommit=false` 的 `LocalJdbcTransaction`，严格保障多语句原子提交、InnoDB 行锁生命周期与未提交关闭前安全回滚；
  - 补充 [AlopTransactionFactoryTest.java](../../backend/alop-framework/alop-spring-boot-starter-mybatis/src/test/java/cc/ivera/alop/framework/mybatis/AlopTransactionFactoryTest.java)（含 12 线程无锁 CAS 竞态验证，2/2 PASS），全仓 88 模块回归 **1,085/1,085 PASS** + 真实中间件 Docker IT **13/13 IT 类 / 50/50 PASS**。

### 修复后实机 32 容器 8 场景压测实测数据（含全仓 53 项 P0–P2 无锁并发清零加固）

> 运行环境：`alop-local-e2e` 32 容器全栈（MySQL 8.4 + Redis 7 + RabbitMQ 3.13 + ES 8.15 + RustFS + Nacos 2.5.1 + Sentinel 1.8.8 + Zipkin + 22 Java 服务，强 Token 内部区、Dubbo 3 Triple 与全部 8 份并发加固扩展 DDL 全开），执行命令：`python scripts/run_load_and_resilience_drill.py --nacos-url http://127.0.0.1:8848`。

| 演练场景 | 并发 / 请求量 | 耗时 | 实测吞吐 (RPS) | p50 / p95 / p99 延迟 | 状态码分布与核心断言 | 结论 |
| --- | --- | --- | --- | --- | --- | --- |
| **Scenario A：公开房源目录读压测** | 20 并发 × 200 | `1.43s` | **`139.6`** | `60.4ms / 830.1ms / 871.7ms` | `{200: 200}`，`5xx=0` | ✅ PASS |
| **Scenario B：Dubbo 3 多部门 DataScope 读压测**（`manager ORG_AND_SUB`） | 16 并发 × 160 | `4.23s` | **`37.8`** | `168.1ms / 2619.6ms / 2623.8ms` | `{200: 160}`，`160/160` 精确 4 行权限命中，`5xx=0` | ✅ PASS |
| **Scenario C：无锁乐观 CAS 预订并发竞态**（同单元 9006 同时段） | 12 并发 × 12 | `0.28s` | **`42.6`** | `189.8ms / 278.3ms / 278.3ms` | **`{200: 1, 409: 11}`**，精确 1 胜出 / 11 冲突，**0 超卖**，`5xx=0` | ✅ PASS |
| **Scenario D1：Nacos 动态 Sentinel 限流**（热推 `count=5`） | 10 并发 × 60 | `0.14s` | **`419.9`** | `10.5ms / 84.2ms / 99.7ms` | **`{200: 5, 429: 55}`**，Prometheus `alop_sentinel_gateway_blocked_total` 精确 `0.0 → 55.0`，`5xx=0` | ✅ PASS |
| **Scenario D2：限流恢复后基线回归**（热恢复 `count=300`） | 10 并发 × 50 | `0.16s` | **`309.8`** | `21.9ms / 61.7ms / 70.5ms` | **`{200: 50}`**，`5xx=0` | ✅ PASS |
| **Scenario E：微服务治理与监控快照** | 单次核验 | — | — | — | `svcs=22` / `dubbo=6` / `sentinelRules=13` / `gatewayBlockedTotal=55` | ✅ PASS |
| **Scenario F：AP 应付请款高并发无锁 CAS 竞态**（同笔应付全额抢占） | 12 并发 × 12 | `0.17s` | **`71.8`** | `158.9ms / 165.4ms / 165.4ms` | **`{200: 1, 409: 11}`**，精确 1 胜出 / 11 冲突，**0 超额请款**，`5xx=0` | ✅ PASS |
| **Scenario G：组织多部门替换并发竞态**（同成员主/兼职交替覆写） | 12 并发 × 12 | `0.45s` | **`26.5`** | `266.5ms / 445.3ms / 445.3ms` | **`{200: 12}`**，经 `membership_dept_guard` 无锁 CAS 串行收敛，**0 MySQL 1213 死锁**，终态严格 `active=2, primary=1`，`5xx=0` | ✅ PASS |
| **Scenario H：Gateway Netty EventLoop `X-Trace-Id` 并发隔离** | 20 并发 × 100 | `0.21s` | **`480.6`** | `36.1ms / 56.7ms / 70.1ms` | **`{200: 100}`**，`100/100` 精确 Trace 回显，**0 跨请求串号**，`5xx=0` | ✅ PASS |

---

## 五、Prometheus 告警规则与上线前观测核对

完整告警清单位于 [deployment/k8s/prometheus-alerts.yaml](../../deployment/k8s/prometheus-alerts.yaml)（6 大分组、16 条告警规则）：

| 告警分组 | 关键告警规则 | 生产处置原则 |
| --- | --- | --- |
| `alop.gateway.slo` | `AlopGatewayHigh5xxRate`、`AlopGatewayAdmissionLatencyHigh` | 检查网关 → `alop-iam`/`alop-tenant` mTLS 连通性与下游健康度 |
| `alop.runtime.health` | `AlopPodFrequentRestarts`、`AlopJvmHeapPressure` | 检查 OOM / 探针超时与 GC 指标 |
| `alop.finance.reconciliation` | `AlopReconciliationCriticalOpen`、`AlopWithdrawUnknownStale`、`AlopReconciliationBatchMissing`、`AlopRabbitMqDlqNotEmpty` | 严禁对 `UNKNOWN` 盲目重试；在对账中心完成核查并清理 DLQ |
| `alop.saga.reconciliation` | `AlopSagaManualInterventionBacklog`、`AlopSagaLeaseExpiredStalled`、`AlopSagaRefundReservationUnreconciled` | 查 `GET /api/admin/v1/reconciliation/saga-discrepancies`，核对 `alop.saga.recovery.enabled=true` |
| `alop.security.certificates` | `AlopTenantDirectCertExpiringSoon` | 提前 30 天通过 Vault / ESO 轮换 `TENANT_DIRECT` 商户证书 |
| `alop.governance.sentinel_rpc` | `AlopGatewaySentinelRateLimitSpike`、`AlopServiceSentinelBlockSpike`、`AlopRpcSentinelCircuitBreakActive`、`AlopRpcAuthRejectionDetected` | 通过管理端「微服务治理」控制台核对 Nacos 规则与 `ALOP_INTERNAL_AUTH_TOKEN` 一致性 |

### Grafana 生产监控大盘与 Alertmanager 路由模板
- **Grafana 大盘（3 份 / 24 条 PromQL，已纳入 `verify_production_readiness.py` 校验）**：
  - [alop-gateway-sentinel.json](../../deployment/monitoring/grafana/alop-gateway-sentinel.json)：Gateway RPS / 5xx SLO / p50-p95-p99 延迟、Gateway/MVC/Dubbo 3 Sentinel 限流熔断与 RPC 鉴权拦截趋势；
  - [alop-finance-saga-health.json](../../deployment/monitoring/grafana/alop-finance-saga-health.json)：零容忍 `CRITICAL` 对账异常、Durable Saga `MANUAL_INTERVENTION` / 过期租约积压、`withdraw_order` `UNKNOWN` 驻留时长、退款预留差异、回调结果与 `TENANT_DIRECT` 证书剩余天数；
  - [alop-rpc-runtime-overview.json](../../deployment/monitoring/grafana/alop-rpc-runtime-overview.json)：22 服务存活数、Pod 重启次数、JVM 堆占比、下游 HTTP p95 与 HikariCP 连接池活跃/等待监控。
- **Alertmanager 路由模板**：[deployment/k8s/alertmanager.example.yaml](../../deployment/k8s/alertmanager.example.yaml)（按 `severity=critical` + 财务/Saga/RPC 鉴权告警专项分流至财务 SRE 通道，含 `critical` 抑制 `warning` 规则，全部 Webhook URL 采用 `CHANGE_ME_*` Secret 占位）。

---

## 六、21 库热备/异库冷恢复灾备演练与 CI 全门禁流水线

### 自动化灾备演练（`scripts/backup_and_restore_drill.py`）
- **演练内容**：基于全量 21 库（16 Flyway 域库 + 5 辅助服务库）初始化源 MySQL 8.4 并写入 6 域金丝雀样本行 → 执行一致性热备 `mysqldump --single-transaction --routines --triggers --hex-blob --set-gtid-purged=OFF --databases <21 DBs>` 并 gzip 压缩与 SHA-256 校验 → 冷恢复至全新目标 MySQL 8.4 容器 → 校验 21/21 库、全部表数量、并发生成列唯一索引及 6/6 金丝雀行 100% 一致，完成后清理双容器。
- **最新实测结果**：
  - `python scripts/backup_and_restore_drill.py` → **`BACKUP_RESTORE_DRILL: ALL CHECKS PASSED`**（**`21/21` 数据库、`394/394` 张表完全一致**，热备 `510,314 B → 32,024 B gzip` 耗时 `3.56s`，异库冷恢复耗时 `39.14s`，`5/5` 并发唯一索引与 `6/6` 跨库金丝雀行 100% 匹配，临时容器零残留）；
  - `python scripts/verify_empty_db_extensions_smoke.py` → **21/21 服务空库迁移、扩展表与全部并发护栏列/索引验证通过**。

### GitHub Actions 4 阶段全门禁 CI（[.github/workflows/ci.yml](../../.github/workflows/ci.yml)）
1. `static-and-security-gate`：冻结规范 `spec/alop-v7.0/`、`validate_project.py`、`verify_production_readiness.py`（82 份 K8s + 3 份 Grafana + 5 份 Nacos + 75/75 RBAC + 零悲观锁/零 Map）及 `rotate_mtls_certs.py`（真实 JDK 21 TLS 1.3 三阶段轮换）；
2. `ddl-and-dr-smoke`：21 库空库 DDL 烟雾 + 21 库热备/冷恢复灾备演练；
3. `backend-build-and-docker-it`：单次 88 模块 `mvn clean package`（1,106 单测 + 22 Fat JAR）+ 真实 MySQL 8.4 / RabbitMQ / Redis Docker IT（13 类 / 53 项）；
4. `frontend-tests-and-builds`：管理端单元测试（5/5）与生产构建 + 小程序 `vue-tsc --noEmit` 类型校验、单元测试（4/4）、H5 构建与 `verify_miniapp_release.py`（`mp-weixin` 2MB 包体与零内网泄露门禁）。
