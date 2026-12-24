package com.company.alop.framework.common.concurrency;

import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.common.tenant.TenantContextHolder;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.Semaphore;
import java.util.concurrent.ThreadFactory;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Standard ALOP Cloud V7.0 concurrency utilities separating:
 * <ul>
 *   <li><b>I/O-bound work</b>: Java 21 virtual threads ({@link #newVirtualIoExecutor(String)}
 *       and {@link #newBoundedVirtualExecutor(String, int)} with {@link Semaphore} backpressure
 *       to protect HikariCP/HTTP/provider connection pools).</li>
 *   <li><b>CPU-bound work</b>: bounded platform thread pools ({@link #newBoundedCpuPool(String, int, int)})
 *       with explicit queue bounds and {@link ThreadPoolExecutor.CallerRunsPolicy}.</li>
 * </ul>
 *
 * <p>All helpers support safe {@link TenantContext} propagation and clean {@code finally} restoration.
 */
public final class AlopExecutors {

  private AlopExecutors() {}

  /**
   * Unbounded Java 21 virtual-thread-per-task executor for non-CPU, I/O-bound work.
   * For downstream pools with hard limits (JDBC, third-party APIs), prefer
   * {@link #newBoundedVirtualExecutor(String, int)}.
   */
  public static ExecutorService newVirtualIoExecutor(String namePrefix) {
    String prefix = validatePrefix(namePrefix);
    ThreadFactory factory = Thread.ofVirtual().name(prefix + "-", 0).factory();
    return Executors.newThreadPerTaskExecutor(factory);
  }

  /**
   * Bounded virtual-thread runner that caps concurrent in-flight I/O executions via a
   * {@link Semaphore} so burst traffic cannot exhaust HikariCP or external HTTP pools.
   */
  public static BoundedVirtualExecutor newBoundedVirtualExecutor(String namePrefix, int maxConcurrency) {
    if (maxConcurrency <= 0) {
      throw new IllegalArgumentException("maxConcurrency must be positive");
    }
    return new BoundedVirtualExecutor(newVirtualIoExecutor(namePrefix), maxConcurrency);
  }

  /**
   * Bounded platform thread pool sized for CPU-bound work (pricing, tax, HMAC, serialization).
   * Uses a finite queue and {@link ThreadPoolExecutor.CallerRunsPolicy} for safe backpressure.
   */
  public static ThreadPoolExecutor newBoundedCpuPool(String namePrefix, int threads, int queueCapacity) {
    String prefix = validatePrefix(namePrefix);
    int resolvedThreads = threads > 0 ? threads : Math.max(2, Runtime.getRuntime().availableProcessors());
    if (queueCapacity <= 0) {
      throw new IllegalArgumentException("queueCapacity must be positive");
    }
    AtomicLong seq = new AtomicLong();
    ThreadFactory factory = runnable -> {
      Thread thread = Thread.ofPlatform()
          .daemon(true)
          .name(prefix + "-" + seq.getAndIncrement())
          .unstarted(runnable);
      return thread;
    };
    return new ThreadPoolExecutor(
        resolvedThreads,
        resolvedThreads,
        60L,
        TimeUnit.SECONDS,
        new LinkedBlockingQueue<>(queueCapacity),
        factory,
        new ThreadPoolExecutor.CallerRunsPolicy());
  }

  /** Wraps a {@link Runnable} so it executes under the given {@link TenantContext}. */
  public static Runnable wrapWithTenantContext(TenantContext context, Runnable task) {
    Objects.requireNonNull(context, "context must not be null");
    Objects.requireNonNull(task, "task must not be null");
    return () -> TenantContextHolder.runWith(context, task);
  }

  /** Wraps a {@link Callable} so it executes under the given {@link TenantContext}. */
  public static <T> Callable<T> wrapWithTenantContext(TenantContext context, Callable<T> task) {
    Objects.requireNonNull(context, "context must not be null");
    Objects.requireNonNull(task, "task must not be null");
    return () -> TenantContextHolder.callWith(context, task);
  }

  /**
   * Executes independent read/I/O tasks in parallel on the supplied executor, inheriting the
   * caller's {@link TenantContext} if present, waiting up to {@code timeout} and cancelling
   * stragglers on failure or timeout.
   */
  public static <T> List<T> fanOut(
      List<? extends Callable<T>> tasks, ExecutorService executor, Duration timeout) {
    Objects.requireNonNull(tasks, "tasks must not be null");
    Objects.requireNonNull(executor, "executor must not be null");
    Objects.requireNonNull(timeout, "timeout must not be null");
    if (timeout.isZero() || timeout.isNegative()) {
      throw new IllegalArgumentException("timeout must be positive");
    }
    if (tasks.isEmpty()) {
      return List.of();
    }

    TenantContext inherited = TenantContextHolder.current().orElse(null);
    List<Callable<T>> wrapped = new ArrayList<>(tasks.size());
    for (Callable<T> task : tasks) {
      Objects.requireNonNull(task, "task element must not be null");
      wrapped.add(inherited == null ? task : wrapWithTenantContext(inherited, task));
    }

    long deadlineNanos = System.nanoTime() + timeout.toNanos();
    List<Future<T>> futures = new ArrayList<>(wrapped.size());
    try {
      for (Callable<T> task : wrapped) {
        futures.add(executor.submit(task));
      }
      List<T> results = new ArrayList<>(futures.size());
      for (Future<T> future : futures) {
        long remainingNanos = deadlineNanos - System.nanoTime();
        if (remainingNanos <= 0) {
          throw new CompletionException(new TimeoutException("fanOut timed out after " + timeout));
        }
        results.add(future.get(remainingNanos, TimeUnit.NANOSECONDS));
      }
      return List.copyOf(results);
    } catch (InterruptedException ex) {
      cancelAll(futures);
      Thread.currentThread().interrupt();
      throw new CompletionException(ex);
    } catch (ExecutionException ex) {
      cancelAll(futures);
      Throwable cause = ex.getCause();
      if (cause instanceof RuntimeException re) {
        throw re;
      }
      throw new CompletionException(cause);
    } catch (TimeoutException ex) {
      cancelAll(futures);
      throw new CompletionException(ex);
    } catch (RuntimeException ex) {
      cancelAll(futures);
      throw ex;
    }
  }

  private static void cancelAll(List<? extends Future<?>> futures) {
    for (Future<?> future : futures) {
      future.cancel(true);
    }
  }

  private static String validatePrefix(String namePrefix) {
    if (namePrefix == null || namePrefix.isBlank()) {
      throw new IllegalArgumentException("namePrefix must not be blank");
    }
    return namePrefix.trim();
  }

  /**
   * AutoCloseable virtual-thread runner with a {@link Semaphore} concurrency bound.
   */
  public static final class BoundedVirtualExecutor implements AutoCloseable {

    private final ExecutorService delegate;
    private final Semaphore permits;
    private final int maxConcurrency;

    BoundedVirtualExecutor(ExecutorService delegate, int maxConcurrency) {
      this.delegate = Objects.requireNonNull(delegate, "delegate must not be null");
      this.maxConcurrency = maxConcurrency;
      this.permits = new Semaphore(maxConcurrency, true);
    }

    public int maxConcurrency() {
      return maxConcurrency;
    }

    public <T> Future<T> submit(Callable<T> task) {
      Objects.requireNonNull(task, "task must not be null");
      TenantContext inherited = TenantContextHolder.current().orElse(null);
      Callable<T> effective = inherited == null ? task : wrapWithTenantContext(inherited, task);
      return delegate.submit(() -> {
        permits.acquire();
        try {
          return effective.call();
        } finally {
          permits.release();
        }
      });
    }

    public <T> List<T> fanOut(List<? extends Callable<T>> tasks, Duration timeout) {
      Objects.requireNonNull(tasks, "tasks must not be null");
      Objects.requireNonNull(timeout, "timeout must not be null");
      if (timeout.isZero() || timeout.isNegative()) {
        throw new IllegalArgumentException("timeout must be positive");
      }
      if (tasks.isEmpty()) {
        return List.of();
      }
      long deadlineNanos = System.nanoTime() + timeout.toNanos();
      List<Future<T>> futures = new ArrayList<>(tasks.size());
      try {
        for (Callable<T> task : tasks) {
          futures.add(submit(task));
        }
        List<T> results = new ArrayList<>(futures.size());
        for (Future<T> future : futures) {
          long remaining = deadlineNanos - System.nanoTime();
          if (remaining <= 0) {
            throw new CompletionException(new TimeoutException("bounded fanOut timed out after " + timeout));
          }
          results.add(future.get(remaining, TimeUnit.NANOSECONDS));
        }
        return List.copyOf(results);
      } catch (InterruptedException ex) {
        cancelAll(futures);
        Thread.currentThread().interrupt();
        throw new CompletionException(ex);
      } catch (ExecutionException ex) {
        cancelAll(futures);
        Throwable cause = ex.getCause();
        if (cause instanceof RuntimeException re) {
          throw re;
        }
        throw new CompletionException(cause);
      } catch (TimeoutException ex) {
        cancelAll(futures);
        throw new CompletionException(ex);
      } catch (RuntimeException ex) {
        cancelAll(futures);
        throw ex;
      }
    }

    @Override
    public void close() {
      delegate.close();
    }
  }
}
