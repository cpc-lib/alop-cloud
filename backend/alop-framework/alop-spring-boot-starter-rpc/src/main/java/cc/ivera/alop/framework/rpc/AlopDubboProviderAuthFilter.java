package cc.ivera.alop.framework.rpc;

import cc.ivera.alop.framework.security.InternalTokenVerifier;
import io.micrometer.core.instrument.MeterRegistry;
import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcContext;
import org.apache.dubbo.rpc.RpcException;
import org.slf4j.MDC;

/**
 * Inbound Dubbo 3 provider fail-closed guard mirroring {@code InternalZoneGuardFilter}:
 *
 * <ul>
 *   <li>Constant-time verification of {@code x-internal-token} via {@link InternalTokenVerifier};</li>
 *   <li>Single positive numeric {@code x-tenant-id} enforcement (unless explicitly exempt);</li>
 *   <li>Immediate stripping of {@code x-internal-token} before business handler execution;</li>
 *   <li>Trace ID propagation into SLF4J MDC with guaranteed cleanup in {@code finally}.</li>
 * </ul>
 */
@Activate(group = CommonConstants.PROVIDER, order = -10000)
public class AlopDubboProviderAuthFilter implements Filter {

  @Override
  public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
    String presentedToken = readAttachment(invocation, RpcContextKeys.INTERNAL_TOKEN);
    String tenantRaw = readAttachment(invocation, RpcContextKeys.TENANT_ID);
    String traceId = readAttachment(invocation, RpcContextKeys.TRACE_ID);

    String interfaceName = invoker.getInterface() == null ? "" : invoker.getInterface().getName();
    String methodName = invocation.getMethodName() == null ? "" : invocation.getMethodName();

    if (AlopRpcSecurityContext.isSecurityEnabled()) {
      InternalTokenVerifier verifier = AlopRpcSecurityContext.tokenVerifier();
      if (!verifier.isConfigured() || verifier.verify(presentedToken) != InternalTokenVerifier.Result.ALLOWED) {
        recordAuthRejection("token", interfaceName, methodName);
        throw new RpcException(
            RpcException.FORBIDDEN_EXCEPTION,
            "INTERNAL_TOKEN_REQUIRED: A valid x-internal-token is required for RPC invocation");
      }
      if (!AlopRpcSecurityContext.isTenantExempt(interfaceName, methodName)
          && !isSinglePositiveId(tenantRaw)) {
        recordAuthRejection("tenant", interfaceName, methodName);
        throw new RpcException(
            RpcException.FORBIDDEN_EXCEPTION,
            "INTERNAL_TENANT_REQUIRED: Exactly one positive x-tenant-id is required for RPC invocation");
      }
    }

    // Always strip raw internal token before business implementation runs.
    stripInternalToken(invocation);

    String prevTrace = MDC.get(RpcContextKeys.MDC_TRACE_ID);
    if (traceId != null && !traceId.isBlank()) {
      MDC.put(RpcContextKeys.MDC_TRACE_ID, traceId.trim());
    }
    try {
      return invoker.invoke(invocation);
    } finally {
      if (prevTrace != null) {
        MDC.put(RpcContextKeys.MDC_TRACE_ID, prevTrace);
      } else {
        MDC.remove(RpcContextKeys.MDC_TRACE_ID);
      }
    }
  }

  private static String readAttachment(Invocation invocation, String key) {
    String val = invocation.getAttachment(key);
    if (val == null || val.isBlank()) {
      val = RpcContext.getServerAttachment().getAttachment(key);
    }
    return val;
  }

  private static void stripInternalToken(Invocation invocation) {
    if (invocation.getObjectAttachments() != null) {
      invocation.getObjectAttachments().remove(RpcContextKeys.INTERNAL_TOKEN);
    }
    RpcContext.getServerAttachment().removeAttachment(RpcContextKeys.INTERNAL_TOKEN);
  }

  private static boolean isSinglePositiveId(String raw) {
    return raw != null && raw.trim().matches("[1-9][0-9]*");
  }

  private static void recordAuthRejection(String reason, String iface, String method) {
    MeterRegistry registry = AlopRpcSecurityContext.meterRegistry();
    if (registry != null) {
      registry.counter(
          "alop.rpc.auth.rejected",
          "service", AlopRpcSecurityContext.serviceName(),
          "reason", reason,
          "method", iface + "#" + method).increment();
    }
  }
}
