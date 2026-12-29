package cc.ivera.alop.framework.rpc;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import com.alibaba.csp.sentinel.adapter.dubbo3.fallback.DubboFallback;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import com.alibaba.csp.sentinel.slots.block.degrade.DegradeException;
import com.alibaba.csp.sentinel.slots.block.flow.FlowException;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.dubbo.rpc.AsyncRpcResult;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcException;

/**
 * Fail-closed Sentinel Dubbo 3 fallback handler for both consumer and provider sides.
 *
 * <p>Never fabricates a successful business result on rate limit or circuit break; instead surfaces
 * a deterministic {@link BusinessException} (consumer) or {@link RpcException} (provider) and
 * increments {@code alop.sentinel.rpc.blocked}.
 */
public class AlopDubboSentinelFallback implements DubboFallback {

  private final String side;

  public AlopDubboSentinelFallback(String side) {
    this.side = (side == null || side.isBlank()) ? "unknown" : side.trim();
  }

  @Override
  public Result handle(Invoker<?> invoker, Invocation invocation, BlockException ex) {
    boolean isFlow = ex instanceof FlowException
        || (ex != null && "ParamFlowException".equals(ex.getClass().getSimpleName()));
    boolean isDegrade = ex instanceof DegradeException;
    String kind = isFlow ? "flow" : (isDegrade ? "degrade" : "block");
    String iface = invoker.getInterface() == null ? "unknown" : invoker.getInterface().getName();
    String method = invocation.getMethodName() == null ? "unknown" : invocation.getMethodName();
    String resource = iface + ":" + method;

    MeterRegistry registry = AlopRpcSecurityContext.meterRegistry();
    if (registry != null) {
      registry.counter(
          "alop.sentinel.rpc.blocked",
          "service", AlopRpcSecurityContext.serviceName(),
          "side", side,
          "kind", kind,
          "resource", resource).increment();
    }

    if ("provider".equals(side)) {
      String code = isFlow ? CommonErrors.RATE_LIMITED.code() : CommonErrors.SERVICE_DEGRADED.code();
      return AsyncRpcResult.newDefaultAsyncResult(
          new RpcException(RpcException.LIMIT_EXCEEDED_EXCEPTION, code + ": Sentinel blocked " + resource),
          invocation);
    }
    return AsyncRpcResult.newDefaultAsyncResult(
        new BusinessException(isFlow ? CommonErrors.RATE_LIMITED : CommonErrors.SERVICE_DEGRADED),
        invocation);
  }
}
