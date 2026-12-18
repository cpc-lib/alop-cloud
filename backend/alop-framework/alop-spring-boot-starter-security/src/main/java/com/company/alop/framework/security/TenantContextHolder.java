package com.company.alop.framework.security;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.tenant.TenantContext;
import java.util.Objects;
import java.util.Optional;

/**
 * ThreadLocal holder for the verified downstream {@link TenantContext}.
 * Populated and always cleared by {@link DownstreamTenantJwtFilter}.
 */
public final class TenantContextHolder {

  private static final ThreadLocal<TenantContext> CURRENT = new ThreadLocal<>();

  private TenantContextHolder() {
  }

  public static void set(TenantContext context) {
    CURRENT.set(Objects.requireNonNull(context, "context must not be null"));
  }

  public static Optional<TenantContext> get() {
    return Optional.ofNullable(CURRENT.get());
  }

  public static TenantContext require() {
    TenantContext ctx = CURRENT.get();
    if (ctx == null) {
      throw new BusinessException(CommonErrors.TENANT_CONTEXT_REQUIRED);
    }
    return ctx;
  }

  public static void clear() {
    CURRENT.remove();
  }
}
