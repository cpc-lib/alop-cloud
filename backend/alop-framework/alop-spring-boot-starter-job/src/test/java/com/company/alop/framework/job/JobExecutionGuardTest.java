package com.company.alop.framework.job;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import org.junit.jupiter.api.Test;

class JobExecutionGuardTest {

    private static final Instant START = Instant.parse("2026-12-23T05:00:00Z");

    @Test
    void jobExecutionContextBuildsLeaseKeyAndProtectsImmutability() {
        Map<String, String> attrs = new HashMap<>();
        attrs.put("batch", "nightly");

        JobExecutionContext context = new JobExecutionContext(
                " billing-close ", 9L, " trace-1 ", " node-a ", START, attrs);
        attrs.put("extra", "mutated");

        assertEquals("billing-close", context.jobName());
        assertEquals("trace-1", context.traceId());
        assertEquals("node-a", context.ownerId());
        assertEquals("job:billing-close:t:9", context.leaseKey());
        assertEquals(Map.of("batch", "nightly"), context.attributes());
        assertThrows(UnsupportedOperationException.class, () -> context.attributes().put("x", "y"));

        assertThrows(IllegalArgumentException.class, () ->
                new JobExecutionContext(" ", 1L, "t", "o", START, null));
        assertThrows(IllegalArgumentException.class, () ->
                new JobExecutionContext("j", 0L, "t", "o", START, null));
        assertThrows(IllegalArgumentException.class, () ->
                new JobExecutionContext("j", 1L, "", "o", START, null));
        assertThrows(IllegalArgumentException.class, () ->
                new JobExecutionContext("j", 1L, "t", " ", START, null));
        assertThrows(NullPointerException.class, () ->
                new JobExecutionContext("j", 1L, "t", "o", null, null));
    }

    @Test
    void jobResultFactoriesNormalizeAndValidateCounts() {
        JobResult ok = JobResult.succeeded(5, " done ", START);
        assertEquals(JobResult.Status.SUCCEEDED, ok.status());
        assertEquals(5, ok.processedCount());
        assertEquals(0, ok.failedCount());
        assertEquals("done", ok.message());

        JobResult failed = JobResult.failed(3, 2, null, START);
        assertEquals(JobResult.Status.FAILED, failed.status());
        assertEquals("", failed.message());

        JobResult skipped = JobResult.skippedOverlap("already running", START);
        assertEquals(JobResult.Status.SKIPPED_OVERLAP, skipped.status());

        assertThrows(IllegalArgumentException.class, () ->
                new JobResult(JobResult.Status.SUCCEEDED, -1, 0, "", START));
        assertThrows(IllegalArgumentException.class, () ->
                new JobResult(JobResult.Status.FAILED, 0, -1, "", START));
        assertThrows(NullPointerException.class, () ->
                new JobResult(null, 0, 0, "", START));
        assertThrows(NullPointerException.class, () ->
                new JobResult(JobResult.Status.SUCCEEDED, 0, 0, "", null));
    }

    @Test
    void guardEnforcesLeaseOwnershipExpiryAndTenantIsolation() {
        JobExecutionGuard guard = new JobExecutionGuard();
        Duration duration = Duration.ofSeconds(30);

        Optional<JobExecutionGuard.Lease> t1Lease = guard.tryAcquire("sync", 1L, "owner-1", duration, START);
        assertTrue(t1Lease.isPresent());
        assertFalse(t1Lease.get().isExpired(START.plusSeconds(29)));
        assertTrue(t1Lease.get().isExpired(START.plusSeconds(30)));

        assertTrue(guard.tryAcquire("sync", 1L, "owner-2", duration, START.plusSeconds(5)).isEmpty());
        assertTrue(guard.tryAcquire("sync", 2L, "owner-2", duration, START.plusSeconds(5)).isPresent());

        JobExecutionGuard.Lease wrongOwner = new JobExecutionGuard.Lease(
                t1Lease.get().key(), "owner-wrong", t1Lease.get().expiresAt());
        assertFalse(guard.release(wrongOwner));
        assertTrue(guard.tryAcquire("sync", 1L, "owner-2", duration, START.plusSeconds(10)).isEmpty());

        assertTrue(guard.release(t1Lease.get()));
        Optional<JobExecutionGuard.Lease> reacquired = guard.tryAcquire("sync", 1L, "owner-2", duration, START.plusSeconds(10));
        assertTrue(reacquired.isPresent());

        Optional<JobExecutionGuard.Lease> afterExpiry = guard.tryAcquire("sync", 1L, "owner-3", duration, START.plusSeconds(40));
        assertTrue(afterExpiry.isPresent());
        assertFalse(guard.release(reacquired.get()));
    }

    @Test
    void runExclusiveSkipsOverlapAndAlwaysReleasesLeaseOnException() {
        JobExecutionGuard guard = new JobExecutionGuard();
        JobExecutionContext ctx1 = new JobExecutionContext("reconcile", 1L, "t1", "worker-1", START, null);
        JobExecutionContext ctx2 = new JobExecutionContext("reconcile", 1L, "t2", "worker-2", START.plusSeconds(1), null);
        Duration leaseDuration = Duration.ofMinutes(1);

        assertTrue(guard.tryAcquire("reconcile", 1L, "holder", leaseDuration, START).isPresent());
        AtomicBoolean invoked = new AtomicBoolean(false);
        JobResult skipped = guard.runExclusive(ctx2, leaseDuration, c -> {
            invoked.set(true);
            return JobResult.succeeded(1, "ok", START);
        });
        assertFalse(invoked.get());
        assertEquals(JobResult.Status.SKIPPED_OVERLAP, skipped.status());

        assertTrue(guard.release(new JobExecutionGuard.Lease("job:reconcile:t:1", "holder", START.plus(leaseDuration))));

        assertThrows(IllegalStateException.class, () -> guard.runExclusive(ctx1, leaseDuration, c -> {
            throw new IllegalStateException("boom");
        }));

        JobResult afterError = guard.runExclusive(ctx2, leaseDuration, c -> JobResult.succeeded(2, "ok", START.plusSeconds(2)));
        assertEquals(JobResult.Status.SUCCEEDED, afterError.status());
        assertEquals(2, afterError.processedCount());
    }
}
