# Arthas 线上问题定位操作手册（ALOP Cloud V7.0）

## 1. 生产首选：K8s 临时调试容器（零常驻端口）
生产镜像（`deployment/Dockerfile.service`）默认 **不内置 Arthas、不开放 3658/8563 端口**。
需要排查时使用临时调试容器同进程命名空间 attach：

```bash
kubectl debug -it <pod-name> -n alop \
  --image=hengyunabc/arthas:latest \
  --target=<container-name> \
  --share-processes
```

> 若使用预发/本地调试镜像（`deployment/arthas/Dockerfile.debug`），则手动执行：
> `java -jar /opt/arthas/arthas-boot.jar 1`

## 2. 常用只读诊断命令（必须加限流参数）
- **查看虚拟线程/平台线程阻塞与死锁**：
  - `thread -b`（检测死锁与阻塞线程）
  - `thread -n 10`（CPU 最高的 10 个线程）
- **定位慢调用（务必带 `#cost` 和 `-n`）**：
  - `trace com.company.alop.billing.* * '#cost > 200' -n 5`
- **异常入参采样（严禁打印明文敏感信息/秘钥）**：
  - `watch com.company.alop.payment.* * '{params,throwExp}' -e -x 2 -n 3`
- **CPU / 内存分配火焰图**：
  - `profiler start` → 等待 30s → `profiler stop --format html --file /tmp/profile.html`

## 3. 安全红线（严禁违反）
1. **严禁** 将 `3658` / `8563` 端口暴露到 Service / Ingress / 公网。
2. **严禁** 在生产环境使用 `ognl` / `redefine` 直接修改资金状态（`PaymentOrder`、`PaymentTransaction`、`Bill`、`Receivable`）或绕过 `TenantContext` 校验。
3. **诊断结束必须执行 `stop`**，彻底卸载增强字节码与后台线程，避免影响线上性能。
