package com.company.alop.framework.datascope;

import java.util.Optional;

public final class DataScopeContextHolder {

  private static final ThreadLocal<DataScopeContext> HOLDER = new ThreadLocal<>();

  private DataScopeContextHolder() {
  }

  public static void set(DataScopeContext context) {
    if (context == null) {
      HOLDER.remove();
    } else {
      HOLDER.set(context);
    }
  }

  public static Optional<DataScopeContext> get() {
    return Optional.ofNullable(HOLDER.get());
  }

  public static DataScopeContext require() {
    DataScopeContext ctx = HOLDER.get();
    if (ctx == null) {
      throw new IllegalStateException("DataScopeContext is not present on the current thread");
    }
    return ctx;
  }

  public static void clear() {
    HOLDER.remove();
  }
}
