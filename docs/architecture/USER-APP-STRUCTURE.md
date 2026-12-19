# UniApp 用户端架构

正式目录：`alop-miniapp/`

## 当前状态

- **25/25** 交互页面已对接 `/api/app/v1/**`（12 个 `@/api/*` 模块 + `pages/login/index.vue`）。
- 全量使用 `@/` 路径别名（无跨目录 `./`、`../` 相对导入），命令请求自动附带 `Idempotency-Key`。
- `vue-tsc`、`build:h5`（含同源 `/api/` 代理）与 `build:mp-weixin` 均构建通过，且已在 14 容器 Compose + 无头 Chrome CDP 中跑通登录与实时房源链路。
- 仍待微信开发者工具真机联调，及接入真实外部 OAuth 小程序 `code` 交换服务（当前后端对未校验 `code` 登录 fail-closed 返回 `501 OAUTH_PROVIDER_NOT_CONFIGURED`）。

## 用户侧业务闭环

```text
Auth → Home → Resource / Listing → Viewing → Quotation → Reservation
→ Agreement → Handover → Bill → Payment → Invoice → WorkOrder → Notification → Mine
```

## 代码分层

```text
src/
├── api/            # 按后端 bounded context 分类（@/api/*）
├── components/     # 通用 UI
├── config/         # 环境变量与 H5 同源代理
├── constants/
├── hooks/
├── pages/          # 25 个交互页面
├── store/          # Pinia 状态管理
├── types/          # 请求/响应类型
└── utils/          # request / token / money 等
```

用户端不自行判定资金、合同与排期的最终状态；所有业务真相必须来自后端。
