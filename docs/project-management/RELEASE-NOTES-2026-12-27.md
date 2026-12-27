# ALOP Cloud V7.0 阶段性发版说明（2026-12-27）

> 基线分支：`main`  
> 冻结规范校验：`git diff --exit-code -- spec/alop-v7.0/` 退出码 `0`（零改动）  
> 核心红线：零无类型 `Map`（Mapper/Controller）、零跨目录相对导入（`alop-admin-web` / `alop-miniapp`）、零明文秘钥（全部 `CHANGE_ME` 占位）

---

## 一、本阶段交付亮点

### 1. 多部门与跨服务行级 DataScope 闭环
- **多对多部门归属**：`alop-organization` 扩展 `membership_department_rel`（1 个主部门 + N 个兼职/副部门），`OrganizationDataScopeService` 在 `ORG_ONLY` / `ORG_AND_SUB` 下自动合并主部门、兼职部门及其子树。
- **跨服务真实链路**：`alop-iam` 签发真实 `primaryOrgId` 与 `ORG_AND_SUB`；`alop-asset`、`alop-crm`、`alop-billing` 经 `HttpOrganizationDataScopeResolver` 实时向 `alop-organization` 解析授权部门集并执行行级过滤。
- **管理端交互与权限去重**：
  - `PermissionProvider` 与 `App.tsx` 合并登录/刷新 `GET /api/admin/v1/auth/me` 请求（**3 次 → 1 次**），并在权限加载完成后再渲染受控菜单与组件，彻底消除非管理员（如 `manager`）登录瞬间的 `403` 闪发（实测 `12/12` 请求全 `200`、零 `403`）。
  - 新增通用只读组件 `DataScopeStrip`，在 **`资产与房源`**（含新增 **`楼栋（部门域）`** 独立视图与部门筛选下拉）、**`CRM 与预订`**、**`账单与核销`** 顶部直接展示实时生效的 `effectiveScope` 与授权部门。
  - `OrganizationConsole` 优化为对称双列表单排布，跨服务 DataScope 预览卡片补齐命中部门标签（`#6002` / `#6003` / `#6005`）。
  - 管理端接入防篡改全局 `<Watermark>`，实时展示登录人的主/兼职部门、姓名、账号与日期。

### 2. 房源图库 Outbox → RabbitMQ → `alop-search` → ES `coverUrl` 真·闭环
- **零双写异步一致性**：`AssetMediaService`（`publishToListing` / `setCover` / `reorder` / `softDelete`）在更新 `resource_listing_profile` 快照的同一数据库事务内写入 `asset.listing.published.v1` 至 `mq_outbox`（严格跳过 `OFFLINE` 房源，绝不复活已下架房源）；`AssetMapper` / `JdbcAssetRepository` / `AssetHierarchyService` 保留 `coverUrl` 防止改价覆盖清空封面。
- **运行态事务 bug 修复（`db02a277`）**：修复 Spring Boot `SqlSessionFactoryBean`（`SpringManagedTransaction`）下 `openSession(false)` 默认 `autoCommit=true` 导致 `JdbcOutboxStore` 报 `Outbox operations require an explicit local transaction` 的 `HTTP 500` 问题，新增 `inLocalTransaction` 本地 JDBC 事务封装。
- **启动模板与 K8s 对齐**：
  - `docker-compose.local.yml` 与 `docker-compose.full.yml` 为 `alop-asset` / `alop-search` 补齐 `rabbitmq` 健康依赖、`ALOP_OUTBOX_RELAY_ENABLED=true` 与 ES 消费端配置。
  - `scripts/start_local_stack.py` 在存在 `.env` 时自动追加 `--env-file`（避免重启时丢失高德 Key 等本地环境变量）。
  - 实测房源 `9001` 切换封面并发布 `MINIAPP`：`mq_outbox` 自动投递至 `PUBLISHED`，**3 秒内** ES `_doc/100:9001` 从 `v2` 自动刷新为 `v6` 的新封面，恢复后 **1 秒内**自动回到 `v8` 原封面。

### 3. 全量 22/22 后端微服务本地栈、RustFS 媒体与 K8s 就绪核验
- 本地 `alop-local-e2e` 栈全量 **`30/30 healthy`**（含 `alop-tax`、`alop-file`、`alop-integration`）。
- 高德地图 Web Service v3（`georegeo` + 周边 POI + Redis 分布式缓存 `alop:geo:v1:`）与 RustFS 双桶图库（`resource_media` + `listing_media`）稳定运行。
- K8s 清单同步：补齐 `alop-file` 的 `ALOP_FILE_STORAGE_*` 与 `ALOP_INTERNAL_AUTH_TOKEN`、`alop-integration` 的 `ALOP_INTERNAL_AUTH_TOKEN`、`alop-search` 的 `ALOP_SEARCH_ES_*` 显式配置，以及 `external-secrets.example.yaml` 的 `ALOP_MTLS_STORE_PASSWORD` 与 `SPRING_RABBITMQ_*`（全部 `CHANGE_ME` 占位）。

---

## 二、回归验证结果矩阵

| 校验项 | 命令 / 环境 | 结果 |
| --- | --- | --- |
| **后端全仓 85 模块单元测试** | `mvn -f backend/pom.xml test "-Dmaven.compiler.useIncrementalCompilation=false" -B` | **85/85 模块 `BUILD SUCCESS`，39 测试模块 `983/983 PASS`（`FAIL=0`、`ERR=0`、`SKIP=0`，`02:05 min`）** |
| **真实 MySQL 8.4 + RabbitMQ 3.13 + Redis 7 IT** | `python scripts/verify_rabbit_mysql_docker.py` | **12 类 IT / `47/47 PASS`**（容器零残留） |
| **管理端构建** | `npm --prefix alop-admin-web run build` | **PASS（`10.54s`）**，零跨目录相对导入 |
| **用户端构建（H5 + 微信小程序）** | `npm --prefix alop-miniapp run build:h5` & `build:mp-weixin` | **PASS**，零跨目录相对导入 |
| **K8s 清单校验** | YAML Schema（11 文件 / 63 文档）+ `kubectl apply --dry-run=client` | **59 个核心资源全部通过**（`services.yaml` **`42/42`**）；ESO/PrometheusRule 需在目标集群先装 CRD |
| **管理端浏览器实测（`alice` & `manager`）** | `http://localhost:5173`（`alop-local-e2e` 30/30 容器） | **`auth/me` 去重为 1 次、`manager` 零 `403`、`楼栋（部门域）` 过滤 4→2→4、CRM `3 位`、账单 `ALL 4 张`、JS 错误 `0`** |

---

## 三、生产上线前外部必做门禁

1. 通过 SealedSecrets / External Secrets Operator（Vault）替换 `alop-runtime-secrets` 全部 `CHANGE_ME` 占位值，并接入真实微信/支付宝 OAuth 与商户证书。
2. 在目标 K8s 集群安装 ESO / Prometheus Operator CRD 后执行 `external-secrets.example.yaml` 与 `prometheus-alerts.yaml` 的服务端校验与部署；接入生产 Elasticsearch 集群后将 `alop-search` 的 `ALOP_SEARCH_ES_ENABLED` 置为 `'true'`。
3. 使用微信开发者工具对 `alop-miniapp/dist/build/mp-weixin` 完成真机联调与隐私合规审核。
4. 执行目标集群 mTLS 证书轮换演练、全链路压测与告警联动验证。
