# ALOP Cloud V7.0 · Kubernetes（K8s）新手上手指南

> 本指南面向零基础使用者，结合本机 **Docker Desktop K8s（`desktop-control-plane`）**、**Windows PowerShell** 与仓内 `deployment/k8s/` 清单编写。

## 1. 先记住 5 个核心概念

| K8s 概念 | 大白话 | 本项目对应清单 |
| --- | --- | --- |
| **Namespace（命名空间）** | 把项目所有资源圈在一个独立房间里 | `deployment/k8s/namespace.yaml`（命名空间 `alop-cloud`） |
| **Deployment / Pod** | 跑镜像的最小单位（Pod）+ 保证它一直活着并可扩缩容（Deployment） | `services.yaml`、`gateway-deployment.yaml`、`frontends.yaml` |
| **Service** | 给一组 Pod 固定内部域名与端口（如 `alop-payment:48111`） | 内嵌在上述服务清单中 |
| **ConfigMap / Secret** | 普通配置 vs 密码秘钥（严禁明文入库） | `configmap-common.yaml`、`secrets.example.yaml`、`external-secrets.example.yaml` |
| **Ingress / CronJob** | 外部域名统一入口 / 定时任务 | `ingress.yaml`、`cronjobs.yaml` |

## 2. 本机环境快速确认

```powershell
# 查看节点（Ready 表示集群健康）
kubectl get nodes

# 查看所有命名空间
kubectl get namespaces

# 查看所有命名空间下的 Pod
kubectl get pods -A
```

## 3. 5 分钟零风险上手练习（不碰业务）

```powershell
# 1. 创建练习命名空间
kubectl create namespace k8s-demo

# 2. 启动 nginx（2 副本）
kubectl create deployment hello-nginx --image=nginx:1.27-alpine --replicas=2 -n k8s-demo

# 3. 查看 Pod 状态
kubectl get pods -n k8s-demo

# 4. 转发到本机 8088 端口（浏览器打开 http://127.0.0.1:8088）
kubectl port-forward deployment/hello-nginx 8088:80 -n k8s-demo
```

在新终端窗口练习常用操作：

```powershell
# 查看日志
kubectl logs -l app=hello-nginx -n k8s-demo --tail=20

# 扩容到 3 副本
kubectl scale deployment hello-nginx --replicas=3 -n k8s-demo

# 删掉一个 Pod 观察 K8s 自动补齐
kubectl delete pod <Pod名称> -n k8s-demo
kubectl get pods -n k8s-demo

# 清理练习环境
kubectl delete namespace k8s-demo
```

## 4. 本项目 `alop-cloud` 部署顺序

1. **先做只校验不部署（`dry-run`）**：

   ```powershell
   kubectl apply --dry-run=client --validate=false -f deployment/k8s/namespace.yaml
   kubectl apply --dry-run=client --validate=false -f deployment/k8s/configmap-common.yaml
   kubectl apply --dry-run=client --validate=false -f deployment/k8s/services.yaml
   ```

2. **构建并推送镜像**：将后端可执行 JAR 与前端 `dist` 构建为镜像推到镜像仓库，并更新 `services.yaml`、`gateway-deployment.yaml`、`frontends.yaml` 中的 `image:` 字段。
3. **创建命名空间与秘钥**：

   ```powershell
   kubectl apply -f deployment/k8s/namespace.yaml
   Copy-Item deployment/k8s/secrets.example.yaml deployment/k8s/secrets.local.yaml
   # 手动编辑 secrets.local.yaml，将 CHANGE_ME 替换为真实值（严禁提交 git）
   kubectl apply -f deployment/k8s/secrets.local.yaml
   ```

   > 生产环境建议使用 `external-secrets.example.yaml` 配合 External Secrets Operator / Vault 自动轮换。

4. **按顺序发布服务、入口与监控告警**：

   ```powershell
   kubectl apply -f deployment/k8s/configmap-common.yaml
   kubectl apply -f deployment/k8s/zipkin.yaml
   kubectl apply -f deployment/k8s/services.yaml
   kubectl apply -f deployment/k8s/gateway-deployment.yaml
   kubectl apply -f deployment/k8s/frontends.yaml
   kubectl apply -f deployment/k8s/ingress.yaml
   kubectl apply -f deployment/k8s/cronjobs.yaml
   kubectl apply -f deployment/k8s/prometheus-alerts.yaml
   ```

## 5. 日常排查速查表

| 场景 | 命令 |
| --- | --- |
| 查看全部服务状态 | `kubectl get pods -n alop-cloud` |
| 查看启动失败原因（看底部 `Events`） | `kubectl describe pod <Pod名称> -n alop-cloud` |
| 查看实时日志 | `kubectl logs -f <Pod名称> -n alop-cloud` |
| 查看崩溃前一次日志 | `kubectl logs --previous <Pod名称> -n alop-cloud` |
| 平滑重启业务服务（`StatefulSet`） | `kubectl rollout restart statefulset/alop-payment -n alop-cloud` |
| 平滑重启网关/前端（`Deployment`） | `kubectl rollout restart deployment/alop-gateway -n alop-cloud` |
| 一键回滚发版 | `kubectl rollout undo statefulset/alop-payment -n alop-cloud` |
| 进入容器排查 | `kubectl exec -it <Pod名称> -n alop-cloud -- sh` |
| 临时转发内部端口到本机 | `kubectl port-forward svc/alop-gateway 48080:48080 -n alop-cloud` |

## 6. 常见报错 3 秒判断

- **`ImagePullBackOff`**：镜像地址错误，或私有仓库缺少 `imagePullSecrets`。
- **`CrashLoopBackOff`**：容器已启动但程序退出（常见：数据库连不上、秘钥缺失、Bean/端口冲突）→ 执行 `kubectl logs --previous`。
- **`Pending`**：节点资源（CPU/内存）或存储卷不足 → 执行 `kubectl describe pod` 查看 `Events`。
- **`CreateContainerConfigError`**：引用的 `ConfigMap` 或 `Secret` 键不存在（检查是否漏 `apply` 了秘钥清单）。
