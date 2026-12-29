package cc.ivera.alop.framework.rpc;

import java.util.function.Supplier;

/**
 * Thread-scoped tenant propagation helper for outbound Dubbo 3 RPC calls.
 * Always clears the previous value in {@code finally} to prevent thread-pool bleed.
 */
public final class RpcTenantContext {

  private static final ThreadLocal<Long> CURRENT_TENANT = new ThreadLocal<>();

  private RpcTenantContext() {
  }

  public static Long currentTenantId() {
    return CURRENT_TENANT.get();
  }

  public static <T> T withTenant(long tenantId, Supplier<T> action) {
    Long prev = CURRENT_TENANT.get();
    if (tenantId > 0) {
      CURRENT_TENANT.set(tenantId);
    } else {
      CURRENT_TENANT.remove();
    }
    try {
      return action.get();
    } finally {
      if (prev != null) {
        CURRENT_TENANT.set(prev);
      } else {
        CURRENT_TENANT.remove();
      }
    }
  }

  public static void runWithTenant(long tenantId, Runnable action) {
    withTenant(tenantId, () -> {
      action.run();
      return null;
    });
  }
}
