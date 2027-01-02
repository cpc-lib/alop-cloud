# ALOP Cloud V7.0 阶段性发版说明与生产上线核对清单（2027-01-02）

> 基线分支：`main`（在 [`2026-12-29` 发版基线](RELEASE-NOTES-2026-12-29.md) 之上增量交付，聚焦 **全微服务 Dubbo 3 Triple 统一收口（18/18 提供端）**、**57 项无锁并发与 InnoDB 死锁边界清零**、**分布式/Redis 锁单调递增 `fence_token` 与 10/10 定时任务栅栏化**、**诺诺回调防重放与 K8s/Compose 全环境对齐** 及 **SRE 可观测/灾备/CI 四阶段全门禁**）  
> 冻结规范校验：`git diff --exit-code -- spec/alop-v7.0/` 退出码 `0`（零改动）

---

## 一、本阶段核心增量交付

### 1. 全微服务同步内部调用统一收口至 Dubbo 3 Triple + Nacos（`088f55d4` → `f8dc8bd0`）
- **11 契约 / 16 提供方服务 / 18 `@DubboService` 全覆盖**：
  - 新增 `IamPlatformRpcService`（`alop-iam:20801`，平台鉴权与成员校验，配置 `tenant-header-exempt-methods: [authorizePlatform]` 并强制校验强 Token）与 `TenantInternalRpcService`（`alop-tenant:20800`，租户目录批量查询、代维会话与准入校验）；
  - 在 `alop-common` 新增统一契约 `TenantTerminationReadinessRpcService`，由 `agreement` / `billing` / `tax` / `payment` / `finance` / `invoice` / `ap` / `owner-settlement` 8 个业务与资金域按 `group = alop-readiness-<domain>` 暴露 Triple 服务，由 `alop-tenant` `DubboCompositeTenantTerminationReadinessChecker` 基于 Nacos 动态扇出 fail-closed 聚合校验；
  - 新增 `CrmInternalRpcService`（`alop-crm:20807`）与 `OperationsInternalRpcService`（`alop-operations:20817`）；
  - `alop-infra` `ServiceGovernanceService` 与管理端 `GovernanceConsole.tsx` 升级为 `interface + group` 精确发现并纳管全部 **18/18** `@DubboService`。

### 2. 全仓 53 项无锁并发清零 + 4 处 InnoDB 死锁边界二次加固（`6ea47939` → `d9709f77`）
- **53 项并发缺陷系统性清零**：覆盖 `DurableSagaExecutor` `claim_token` 围栏写、网关 Reactor Netty `X-Trace-Id` MDC 零串号、`payment_allocation` 发票/退款原子预占计数器、支付渠道流水非空唯一索引、JWT 密钥单事务轮换、组织多部门 `membership_dept_guard` 串行收敛、高德地理单飞与 Lua 月度配额、8 份扩展并发唯一约束 DDL；
- **4 处多行锁序与间隙锁边界清零（`d9709f77`）**：
  - `alop-ap` `reconcileUnknownPayouts`、`MyBatisPaymentRequestRepository` 与 `ApMapper.xml` 统一按 `payable_id ASC` 升序加锁，消除与批量请款/执行的 AB-BA 行锁死锁；
  - `alop-asset` `AssetMediaService` 为无挂网档案的新房源自动初始化 `OFFLINE` 守护行后再执行事务首句 `bumpListingProfileVersionCas`，根除并发 `DELETE + INSERT listing_media` 间隙锁死锁，并在 `reorder` 中按 `mediaId ASC` 升序更新；
  - `alop-iam` `replaceUserRoles` / `replaceRolePermissions` 与 `alop-crm` `createViewing` 对关联 ID 去重并升序写入。

### 3. 分布式锁与 Redis 锁单调递增 `fence_token` + 10/10 定时任务栅栏化（`7a109d56` → 当前提交）
- **Kleppmann Fencing Token 原子实现**：
  - `LockLease` 新增严格正整数单调 `fenceToken()` 与 `supersedes(long)`；新增下游高水位校验契约 `FencingTokenTracker`；
  - `RedisDistributedLockClient` 通过单往返原子 Lua 脚本递增同 CRC16 槽位序列键 `<prefix>fence:{<fullLockKey>}`（兼容 Redis Standalone / Sentinel / Cluster 零 `CROSSSLOT`，附 24h 滑动 TTL 零内存泄漏），并以 `<fenceToken>:<ownerToken>` 首冒号编码实现 `(ownerToken, fenceToken)` 双重校验释放/续期与 `tryAdvanceFence` 僵尸写拦截；
  - `DistributedLockClient.runWithLease` / `runIfAcquiredFenced` 内置自动高水位预检与 `isFenceCurrent` 中段续检，全仓 **10/10** 多副本 `@Scheduled` 定时任务全部接入（多批次外部查单中段被抢占即停）；
  - 接入 Micrometer 低基数指标 `alop_distributed_lock_acquisitions_total{outcome}` 与 `alop_distributed_lock_fence_rejections_total{operation="advance|release|renew"}`，联动 `PrometheusRule`（`AlopDistributedLockFenceRejectionDetected` / `AlopDistributedLockErrorSpike`）与 Grafana 运行时大盘。

### 4. 生产配置对齐、诺诺回调防重放与 SRE 灾备/CI 全门禁
- **诺诺电子发票回调安全对齐**：`InvoiceCallbackV1Controller` 补齐 `X-Callback-Timestamp`、`X-Callback-Nonce` + `RedisCallbackReplayGuard`（可重试 `503` 自动释放 Nonce）与 `X-Callback-Key-Id` 双秘钥轮换；
- **K8s 与 Compose 双栈 11/11 Redis & 21/21 强 Token 对齐**：补齐 `deployment/k8s/services.yaml`、`docker-compose.local.yml` 与 `docker-compose.full.yml`（全 32 容器含 `elasticsearch`/`rustfs`）中全部 11 个 Redis 服务的连接配置、`3/3` 回调 Redis 防重放存储、`21/21` 内部区强 Token 与 `ALOP_SAGA_RECOVERY_ENABLED=true`；
- **SRE 灾备、双端单测与 CI 四阶段流水线**：新增 3 份 Grafana 生产大盘（26 条 PromQL）、Alertmanager 路由模板、21 库热备/异库冷恢复自动化演练 `scripts/backup_and_restore_drill.py`（`394/394` 张表 100% 一致）、双端核心单测（Admin `5/5` + MiniApp `4/4` + `vue-tsc` 0 报错）及 `.github/workflows/ci.yml` 4 阶段并行门禁。

---

## 二、发版验证基线

| 验证维度 | 命令 | 实测结果 |
| --- | --- | --- |
| 后端全仓构建与单测 | `mvn -f backend/pom.xml clean package "-Dmaven.compiler.useIncrementalCompilation=false" -B` | **88/88 BUILD SUCCESS**，**1,116/1,116 PASS**（22/22 Fat JAR） |
| 真实中间件 Docker IT | `python scripts/verify_rabbit_mysql_docker.py` | **14/14 IT 类全绿**（MySQL 8.4 + RabbitMQ 3.13 + Redis 7，零残留容器） |
| K8s 生产 HA 服务端校验 | `kubectl kustomize deployment/k8s-overlays/prod-ha \| kubectl apply --dry-run=server -f -` | **72 对象服务端 Dry-Run 全部通过**（K8s `v1.37.0`） |
| Compose 32 容器语法与拓扑 | `docker compose -f deployment/docker-compose/docker-compose.{local,full}.yml config -q` | **local (32) / full (32) 全部通过** |
| 上线前静态全门禁 | `python scripts/verify_production_readiness.py` | **`GO_LIVE_GATE: ALL CHECKS PASSED`**（`SPEC_EXIT=0`） |

---

## 三、生产上线前外部必做核对清单

1. **秘钥与外部凭据注入**：通过 External Secrets Operator / SealedSecrets 替换 `alop-runtime-secrets` 中全部 38 项 `CHANGE_ME*` 占位符（`ALOP_INTERNAL_AUTH_TOKEN` ≥32 字符随机强秘钥、`ALOP_IAM_KEY_ENCRYPTION_KEY`、3 项外部回调 HMAC 秘钥、MySQL/Redis/RabbitMQ/Nacos 凭据及微信支付 V3 / 支付宝 / 诺诺 / 高德 / RustFS 生产凭据）。
2. **微信小程序真机发版**：在微信开发者工具打开 `alop-miniapp/dist/build/mp-weixin` 配置正式合法域名并完成真机扫码支付/订阅消息联调。
3. **生产集群首轮演练**：上线前在目标 K8s 集群执行一次 `scripts/rotate_mtls_certs.py --k8s-drill`、`scripts/backup_and_restore_drill.py` 与 Alertmanager 实名告警通道（钉钉/飞书/企微/PagerDuty）连通性拨测。
