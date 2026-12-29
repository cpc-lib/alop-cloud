package cc.ivera.alop.framework.rpc;

import java.util.UUID;
import org.apache.dubbo.common.constants.CommonConstants;
import org.apache.dubbo.common.extension.Activate;
import org.apache.dubbo.rpc.Filter;
import org.apache.dubbo.rpc.Invocation;
import org.apache.dubbo.rpc.Invoker;
import org.apache.dubbo.rpc.Result;
import org.apache.dubbo.rpc.RpcException;
import org.slf4j.MDC;

/**
 * Outbound Dubbo 3 consumer filter attaching strong internal credentials, verified tenant ID,
 * caller service identity, and distributed trace ID to every RPC invocation.
 */
@Activate(group = CommonConstants.CONSUMER, order = -10000)
public class AlopDubboConsumerAuthFilter implements Filter {

  @Override
  public Result invoke(Invoker<?> invoker, Invocation invocation) throws RpcException {
    String token = AlopRpcSecurityContext.internalToken();
    if (token != null && !token.isEmpty()) {
      invocation.setAttachment(RpcContextKeys.INTERNAL_TOKEN, token);
    }

    String caller = AlopRpcSecurityContext.serviceName();
    invocation.setAttachment(RpcContextKeys.CALLER_SERVICE, caller);

    String tenantRaw = null;
    Long ctxTenant = RpcTenantContext.currentTenantId();
    if (ctxTenant != null && ctxTenant > 0) {
      tenantRaw = Long.toString(ctxTenant);
    } else {
      tenantRaw = invocation.getAttachment(RpcContextKeys.TENANT_ID);
      if (tenantRaw == null || tenantRaw.isBlank()) {
        tenantRaw = extractLeadingPositiveLongTenant(invocation);
      }
    }
    if (tenantRaw != null && !tenantRaw.isBlank()) {
      invocation.setAttachment(RpcContextKeys.TENANT_ID, tenantRaw);
    }

    String traceId = MDC.get(RpcContextKeys.MDC_TRACE_ID);
    if (traceId == null || traceId.isBlank()) {
      traceId = invocation.getAttachment(RpcContextKeys.TRACE_ID);
    }
    if (traceId == null || traceId.isBlank()) {
      traceId = UUID.randomUUID().toString();
    }
    invocation.setAttachment(RpcContextKeys.TRACE_ID, traceId);

    return invoker.invoke(invocation);
  }

  private static String extractLeadingPositiveLongTenant(Invocation invocation) {
    Object[] args = invocation.getArguments();
    if (args != null && args.length > 0 && args[0] instanceof Long id && id > 0) {
      return Long.toString(id);
    }
    return null;
  }
}
