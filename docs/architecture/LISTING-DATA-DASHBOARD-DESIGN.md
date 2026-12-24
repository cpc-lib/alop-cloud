# ALOP Cloud 房源数据大屏设计方案

> 状态：已评审待实施（Phase 1 就绪）  
> 适用范围：`alop-search`（Elasticsearch 8.15.3）、`alop-asset`、`alop-admin-web`  
> 约束前提：严格遵循 [AGENTS.md](../../AGENTS.md) 全部红线（冻结基线 `spec/alop-v7.0/` 只读、多租户强制隔离、前端统一 `@/` 别名、禁止 MySQL+ES 双写）

---

## 1. 设计目标与原则

1. **真数据驱动**：避免硬编码展示数据，优先通过 `alop-search`（Elasticsearch `aggs`）实现秒级多维聚合，避免重统计 SQL 直击 MySQL 交易主库。
2. **多租户与权限隔离**：所有大屏接口统一经过 `DownstreamTenantJwtFilter` + `@RequirePermission("asset:view")` + `DataScope` 行级过滤；平台管理员如需跨租户总览，仅返回脱敏聚合指标。
3. **双模式与业务闭环**：提供**浅色瑞士数据驾驶舱**（日常经营）与**深色全屏投屏模式**（会议室/展厅）一键切换，支持全局联动筛选（Cross-filtering）并可点击预警房源直达台账编辑抽屉。

---

## 2. 数据架构与指标来源

| 指标模块 | 推荐数据源 | 聚合/更新策略 |
| --- | --- | --- |
| 实时库存与多维分布（城市 / 业态 / 价格段 / 朝向 / 地铁距离环带） | `alop-search`（ES `alop_listing_read`） | 单次 ES `aggs`（`terms`、`range`、`avg`、`sum`），秒级准实时 |
| 招租转化漏斗（浏览 → 约看 → 锁房预订 → 签约） | `alop-crm` / `alop-reservation` / `alop-agreement` | 轻量汇总表或缓存，分钟级刷新 |
| 经营效率与趋势（出租率趋势 / 月租坪效 / 应收回款率） | `alop-billing` / `alop-finance` | 按日/月快照表，小时级 / T+1 |
| 风险预警与明细下钻（空置 > 30 天 / 待上架 / 已下架） | `alop-asset` | 实时查询并支持跳转房源详情抽屉 |

---

## 3. 16:9 驾驶舱布局蓝图

```text
┌──────────────────────────────────────────────────────────────────────────┐
│  顶部栏：房源经营驾驶舱   [城市切换] [业态筛选] [时间范围]  [刷新] [全屏投屏] │
├──────────────────────────────────────────────────────────────────────────┤
│  核心 KPI 条（等宽数字 tabular-nums + 环比）：                             │
│  [在租房源] [综合出租率] [可租总面积] [均价元/㎡/月] [平均空置天] [本月新签] │
├──────────────────┬─────────────────────────────┬─────────────────────────┤
│ 左侧：房源结构   │ 中间：空间分布主视觉         │ 右侧：经营与转化         │
│ • 业态占比环形图 │ • 多城市/商圈气泡散点地图    │ • 招租转化漏斗图         │
│ • 月租价格段柱图 │   (内置 GeoJSON 离线渲染)    │ • 近12月出租率/均价折线  │
│ • 朝向偏好分布   │ • 地铁距离环带分布           │ • 高空置预警 TOP 5 清单  │
│                  │   (500m / 1km / 2km / 2km+)  │   (点击直达编辑抽屉)     │
├──────────────────┴─────────────────────────────┴─────────────────────────┤
│ 底部动态：实时事件条（新审批上架 / 逻辑下架 / 预约看房 / 合同签署）         │
└──────────────────────────────────────────────────────────────────────────┘
```

### 配色与视觉规范
- 沿用 `alop-admin-cloud` 设计系统：主色深青绿 `#0E6F64`、中性灰阶层级、数字统一 `font-variant-numeric: tabular-nums`。
- 禁止无意义的 3D 旋转地球与过重霓虹光晕，保证信息密度与可读性。

---

## 4. 后端接口契约（Phase 1）

在 `alop-search` 中新增只读聚合接口：

- **路径**：`GET /api/admin/v1/search/listings/dashboard`
- **鉴权**：`@RequirePermission("asset:view")`，`tenantId` 仅取自 `TenantContext`
- **查询参数**（全部可选）：
  - `cityCode`：按城市联动下钻（如 `SHANGHAI`、`BEIJING`）
  - `resourceType`：按业态联动下钻（如 `APARTMENT_UNIT`、`OFFICE_UNIT`、`RETAIL_SHOP`、`PARKING_SPACE`）
- **返回结构（`data`）**：
  - `kpi`：`publishedCount`、`offlineCount`、`totalArea`、`avgMonthlyRent`、`avgRentPerSqm`、`cityCount`
  - `cities`：`[{ cityCode, cityName, count }]`（ES `terms` 聚合）
  - `resourceTypes`：`[{ code, count }]`（ES `terms` 聚合）
  - `priceBuckets`：`[{ label, min, max, count }]`（`0–4k` / `4k–7k` / `7k–15k` / `15k+`）
  - `orientations`：`[{ code, count }]`（ES `terms` 聚合）
  - `distanceBands`：`[{ label, min, max, count }]`（`500m内` / `500m–1km` / `1km–2km` / `2km+`）
- **降级策略**：未启用 ES 时自动由 `InMemoryListingSearchGateway` 提供同语义内存聚合，保持本地无 ES 环境和单测稳定可用。

---

## 5. 前端技术选型（`alop-admin-web`）

- 框架：复用 React 19 + TypeScript + Ant Design 5 + Tailwind v4（统一 `@/` 导入别名）。
- 图表：引入 **ECharts**（按需引入 `bar` / `line` / `pie` / `funnel` / `map` / `scatter`）。
- 地图：使用内置中国/主要城市 GeoJSON 离线渲染，无第三方外网地图 Key 依赖。
- 交互：支持点击任意维度联动过滤（Cross-filtering）、全屏 API 投屏切换、浅色/深色主题切换、空态兜底与跳转房源台账抽屉。

---

## 6. 分阶段实施路线

### Phase 1 — 房源库存与多维分布大屏（MVP）
1. `alop-search`：`SearchListingGateway` 新增 `aggregateDashboard(...)`（实现 `ElasticsearchListingIndexGateway` 与 `InMemoryListingSearchGateway`）+ `SearchV1Controller` 暴露 `/api/admin/v1/search/listings/dashboard`。
2. `alop-admin-web`：安装 ECharts，新增「数据大屏」菜单与页面，完成 KPI 条、城市/业态/价格段/朝向/距离环带图表、联动筛选与深色全屏投屏模式。
3. 校验：`alop-search-server` 单测、`alop-admin-web` 构建、本地真实 ES 数据联调与浏览器视觉验收。

### Phase 2 — 经营转化与财务趋势
1. 接入 `alop-crm` / `alop-reservation` / `alop-agreement` 汇总指标，补齐招租转化漏斗与近 12 个月出租率/均价双轴折线图。
2. 接入 `alop-asset` 高空置风险预警清单（点击直达台账编辑抽屉调价/下架）。

### Phase 3 — 地理热力与实时动态流
1. 接入内置 GeoJSON 城市/商圈气泡散点地图。
2. 接入 SSE/轮询播报实时上架、逻辑下架、预约看房与签约动态。
