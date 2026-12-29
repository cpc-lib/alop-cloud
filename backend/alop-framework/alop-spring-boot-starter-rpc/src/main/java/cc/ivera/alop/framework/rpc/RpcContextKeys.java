package cc.ivera.alop.framework.rpc;

/** Canonical Dubbo 3 RPC attachment keys propagated across service boundaries. */
public final class RpcContextKeys {

  public static final String INTERNAL_TOKEN = "x-internal-token";
  public static final String TENANT_ID = "x-tenant-id";
  public static final String TRACE_ID = "x-trace-id";
  public static final String CALLER_SERVICE = "x-caller-service";
  public static final String MDC_TRACE_ID = "traceId";

  private RpcContextKeys() {
  }
}
