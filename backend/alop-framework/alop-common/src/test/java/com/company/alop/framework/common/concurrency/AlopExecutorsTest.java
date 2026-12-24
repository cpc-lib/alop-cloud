package com.company.alop.framework.common.concurrency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.framework.common.tenant.TenantContextHolder;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class AlopExecutorsTest {

  @Test
  void virtualIoExecutorRunsOnNamedVirtualThreads() throws Exception {
    try (ExecutorService exec = AlopExecutors.newVirtualIoExecutor("alop-io")) {
      var res = exec.submit(() -> new ThreadInfo(Thread.currentThread().isVirtual(), Thread.currentThread().getName())).get();
      assertTrue(res.virtual());
      assertTrue(res.name().startsWith("alop-io-"));
    }
  }

  @Test
  void boundedCpuPoolUsesNamedPlatformThreadsAndBackpressure() throws Exception {
    ThreadPoolExecutor pool = AlopExecutors.newBoundedCpuPool("alop-cpu", 2, 4);
    try {
      assertEquals(2, pool.getCorePoolSize());
      assertEquals(2, pool.getMaximumPoolSize());
      assertEquals(ThreadPoolExecutor.CallerRunsPolicy.class, pool.getRejectedExecutionHandler().getClass());
      var res = pool.submit(() -> new ThreadInfo(Thread.currentThread().isVirtual(), Thread.currentThread().getName())).get();
      assertFalse(res.virtual());
      assertTrue(res.name().startsWith("alop-cpu-"));
    } finally {
      pool.shutdownNow();
    }
  }

  @Test
  void boundedVirtualExecutorEnforcesMaxConcurrencyCap() {
    AtomicInteger current = new AtomicInteger();
    AtomicInteger peak = new AtomicInteger();
    int maxConcurrency = 4;

    try (AlopExecutors.BoundedVirtualExecutor exec =
        AlopExecutors.newBoundedVirtualExecutor("alop-bvt", maxConcurrency)) {
      List<Callable<Integer>> tasks = new ArrayList<>();
      for (int i = 0; i < 20; i++) {
        int id = i;
        tasks.add(() -> {
          int inFlight = current.incrementAndGet();
          peak.accumulateAndGet(inFlight, Math::max);
          try {
            Thread.sleep(10);
            return id;
          } finally {
            current.decrementAndGet();
          }
        });
      }
      List<Integer> results = exec.fanOut(tasks, Duration.ofSeconds(5));
      assertEquals(20, results.size());
      assertTrue(peak.get() <= maxConcurrency, "Peak concurrency " + peak.get() + " exceeded " + maxConcurrency);
      assertTrue(peak.get() > 1, "Expected parallel execution");
    }
  }

  @Test
  void tenantContextPropagatesWithoutCrossTenantLeakage() throws Exception {
    TenantContext tenantA = new TenantContext(1001L, 11L, 101L);
    TenantContext tenantB = new TenantContext(2002L, 22L, 202L);

    assertTrue(TenantContextHolder.current().isEmpty());
    BusinessException denied = assertThrows(BusinessException.class, TenantContextHolder::require);
    assertEquals(CommonErrors.TENANT_ACCESS_DENIED, denied.error());

    try (ExecutorService exec = AlopExecutors.newVirtualIoExecutor("alop-tenant-io")) {
      List<Long> observed = TenantContextHolder.callWith(tenantA, () ->
          AlopExecutors.fanOut(
              List.of(
                  () -> TenantContextHolder.require().tenantId(),
                  () -> TenantContextHolder.callWith(tenantB, () -> TenantContextHolder.require().tenantId()),
                  () -> TenantContextHolder.require().tenantId()),
              exec,
              Duration.ofSeconds(2)));
      assertEquals(List.of(1001L, 2002L, 1001L), observed);
    }

    assertTrue(TenantContextHolder.current().isEmpty(), "TenantContext must be cleared after scoped call");
  }

  @Test
  void virtualThreadFanOutAchievesAtLeast5xSpeedupOverSerialIo() throws Exception {
    int taskCount = 16;
    long ioDelayMs = 20L;

    long serialStart = System.nanoTime();
    for (int i = 0; i < taskCount; i++) {
      Thread.sleep(ioDelayMs);
    }
    long serialElapsedMs = (System.nanoTime() - serialStart) / 1_000_000L;

    List<Callable<Integer>> tasks = new ArrayList<>(taskCount);
    for (int i = 0; i < taskCount; i++) {
      int idx = i;
      tasks.add(() -> {
        Thread.sleep(ioDelayMs);
        return idx;
      });
    }

    long parallelElapsedMs;
    try (ExecutorService exec = AlopExecutors.newVirtualIoExecutor("alop-bench")) {
      long parallelStart = System.nanoTime();
      List<Integer> out = AlopExecutors.fanOut(tasks, exec, Duration.ofSeconds(5));
      parallelElapsedMs = Math.max(1L, (System.nanoTime() - parallelStart) / 1_000_000L);
      assertEquals(taskCount, out.size());
    }

    double speedup = (double) serialElapsedMs / (double) parallelElapsedMs;
    assertTrue(
        speedup >= 5.0,
        "Expected >=5x speedup for I/O fan-out; serial=" + serialElapsedMs + "ms, parallel="
            + parallelElapsedMs + "ms, speedup=" + String.format("%.2fx", speedup));
  }

  @Test
  void fanOutEnforcesTimeout() {
    try (ExecutorService exec = AlopExecutors.newVirtualIoExecutor("alop-timeout")) {
      CompletionException ex = assertThrows(
          CompletionException.class,
          () -> AlopExecutors.fanOut(
              List.of(() -> {
                Thread.sleep(500);
                return 1;
              }),
              exec,
              Duration.ofMillis(40)));
      assertTrue(ex.getCause() instanceof TimeoutException);
    }
  }

  private record ThreadInfo(boolean virtual, String name) {}
}
