# 本地联调、测试与 K8s 部署手册

> 所有命令均为当前仓库已验证入口；在 Windows PowerShell 5.1 下请使用 `;` 分隔命令（勿用 `&&`）。

## 1. 后端构建与单元测试

```powershell
# 全仓 85 模块单元测试（无需 Docker，当前基线 435/435 PASS）
mvn -f backend/pom.xml test -B

# 全仓 85 模块打包并生成 22/22 可执行 Fat JAR
mvn -f backend/pom.xml package -DskipTests -B
```

注意：`alop-tenant-server`、`alop-iam-server`、`alop-reservation-server`、`alop-agreement-server`、`alop-billing-server`、`alop-payment-server` 配置了 `<classifier>exec</classifier>`，以便其他模块（如 `alop-test-support`、`alop-finance-server`）在 Maven Reactor 中编译测试类时引用普通 JAR，可执行 JAR 后缀为 `-exec.jar`。

## 2. 真实 MySQL + RabbitMQ + Redis 集成测试

```powershell
# 自动拉起一次性容器、执行 Flyway 迁移、跑完 12 类 IT（47/47）并清理容器与卷
python scripts/verify_rabbit_mysql_docker.py
```

## 3. 本地 14 容器 Compose + HMAC 回调 + 无头 Chrome E2E

```powershell
# 启动 14 容器（含 Payment/Notification/Admin 5173/MiniApp H5 5174）并跑 HTTP + 浏览器 E2E
python scripts/start_local_stack.py --browser-e2e

# 若已完成 Maven / 前端构建，可跳过构建
python scripts/start_local_stack.py --skip-build --browser-e2e

# 清理容器与数据卷
python scripts/start_local_stack.py --down
```

默认情况下，`docker-compose.local.yml` 中的 `ALOP_LOCAL_PAYMENT_CALLBACK_SECRET` 与 `ALOP_LOCAL_NOTIFICATION_CALLBACK_SECRET` 为空（fail-closed 返回 `503 CALLBACK_VERIFIER_NOT_CONFIGURED`）。通过 `start_local_stack.py` 启动时，脚本会使用 `secrets.token_hex(16)` 为当次运行注入随机临时秘钥并验证 HMAC 回调。

## 4. 全量 27 容器启动与 20 库初始化脚本

```powershell
# 生成包含 16 个 Flyway 域库 + 4 个辅助服务库（infra/workflow/operations/file）的 init-full.sql
python scripts/generate_full_init_sql.py

# 生成本地自签 mTLS PKCS12 证书（仅限本地联调）
python scripts/start_local_stack.py --prepare-only
```

全量编排文件：`deployment/docker-compose/docker-compose.full.yml`（22 个 Java 服务 + MySQL/Redis/RabbitMQ + 2 前端，共 27 个服务）。本地构建镜像 Dockerfile 见 `deployment/Dockerfile.service`。

## 5. 前端构建

```powershell
# 管理端（React + Vite，统一 @/ 别名）
npm --prefix alop-admin-web run build

# 用户端（UniApp Vue3 + Vite，统一 @/ 别名）
npm --prefix alop-miniapp run build:h5
npm --prefix alop-miniapp run build:mp-weixin
```

## 6. Kubernetes 清单与秘钥管理

清单位于 `deployment/k8s/`（Namespace / ConfigMap / Gateway / 21 服务 Deployment & Service / Frontends / Ingress / PrometheusRule 告警规则）。

- **秘钥模板**：`deployment/k8s/secrets.example.yaml`（全部为 `CHANGE_ME` 占位，严禁提交真实秘钥）。
- **最小权限挂载**：`deployment/k8s/services.yaml` 为全部 21 个服务通过 `secretKeyRef` 挂载 `SPRING_DATASOURCE_USERNAME` 与 `SPRING_DATASOURCE_PASSWORD`；仅 `alop-iam` 额外挂载 `ALOP_IAM_KEY_ENCRYPTION_KEY`，仅 `alop-payment` 额外挂载 `ALOP_PAYMENT_CALLBACK_SECRET`，仅 `alop-notification` 额外挂载 `ALOP_NOTIFICATION_CALLBACK_SECRET`。

## 7. 生产上线前外部必做门禁

1. 通过 SealedSecrets / External Secrets Operator 替换 `alop-runtime-secrets` 全部占位值，并接入真实 OAuth 小程序登录交换实现。
2. 使用微信开发者工具对 `alop-miniapp/dist/build/mp-weixin` 完成真机联调。
3. 在目标 K8s 集群执行真实部署、mTLS 证书轮换、全链路压测与告警联动演练。
