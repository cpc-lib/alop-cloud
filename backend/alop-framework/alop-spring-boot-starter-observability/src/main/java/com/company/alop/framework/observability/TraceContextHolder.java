package com.company.alop.framework.observability;

import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.Callable;

/**
 * Thread-scoped holder for {@link TraceContext} compatible with Java 21 virtual threads
 * and bounded platform thread pools.
 *
 * <p>Always restores the previous binding in a {@code finally} block to prevent trace or
 * tenant metadata leakage across reused threads.
 */
public final class TraceContextHolder {

  private static final ThreadLocal<TraceContext> CURRENT = new ThreadLocal<>();

  private TraceContextHolder() {}

  public static Optional<TraceContext> current() {
    return Optional.ofNullable(CURRENT.get());
  }

  public static void runWith(TraceContext context, Runnable task) {
    Objects.requireNonNull(context, "context must not be null");
    Objects.requireNonNull(task, "task must not be null");
    TraceContext previous = CURRENT.get();
    CURRENT.set(context);
    try {
      task.run();
    } finally {
      restore(previous);
    }
  }

  public static <T> T callWith(TraceContext context, Callable<T> task) throws Exception {
    Objects.requireNonNull(context, "context must not be null");
    Objects.requireNonNull(task, "task must not be null");
    TraceContext previous = CURRENT.get();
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

  private static void restore(TraceContext previous) {
    if (previous == null) {
      CURRENT.remove();
    } else {
      CURRENT.set(previous);
    }
  }
}
