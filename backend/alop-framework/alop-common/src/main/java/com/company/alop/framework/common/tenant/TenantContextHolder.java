package com.company.alop.framework.common.tenant;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;

/**
 * Thread-scoped holder for {@link TenantContext} that safely supports propagation
 * across Java 21 virtual threads and bounded platform thread pools.
 *
 * <p>All scoped operations restore the previous binding in a {@code finally} block
 * so tenant identity can never leak across pooled or reused threads. Missing context
 * fails closed via {@link #require()}.
 */
public final class TenantContextHolder {

  private static final ThreadLocal<TenantContext> CURRENT = new ThreadLocal<>();

  private TenantContextHolder() {}

  public static Optional<TenantContext> current() {
    return Optional.ofNullable(CURRENT.get());
  }

  public static TenantContext require() {
    TenantContext ctx = CURRENT.get();
    if (ctx == null) {
      throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
    }
    return ctx;
  }

  public static void runWith(TenantContext context, Runnable task) {
    Objects.requireNonNull(context, "context must not be null");
    Objects.requireNonNull(task, "task must not be null");
    TenantContext previous = CURRENT.get();
    CURRENT.set(context);
    try {
      task.run();
    } finally {
      restore(previous);
    }
  }

  public static <T> T callWith(TenantContext context, Callable<T> task) throws Exception {
    Objects.requireNonNull(context, "context must not be null");
    Objects.requireNonNull(task, "task must not be null");
    TenantContext previous = CURRENT.get();
    CURRENT.set(context);
    try {
      return task.call();
    } finally {
      restore(previous);
    }
  }

  public static void clear() {
    CURRENT.remove();
  }

  private static void restore(TenantContext previous) {
    if (previous == null) {
      CURRENT.remove();
    } else {
      CURRENT.set(previous);
    }
  }
}
