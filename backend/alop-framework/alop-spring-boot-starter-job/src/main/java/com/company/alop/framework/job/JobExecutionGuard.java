package com.company.alop.framework.job;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Optimistic lease-token guard preventing overlapping executions of the same
 * tenant-scoped job without blocking threads or using database row locks.
 */
public final class JobExecutionGuard {

    public record Lease(String key, String ownerToken, Instant expiresAt) {
        public Lease {
            if (key == null || key.isBlank()) {
                throw new IllegalArgumentException("key must not be blank");
            }
            if (ownerToken == null || ownerToken.isBlank()) {
                throw new IllegalArgumentException("ownerToken must not be blank");
            }
            Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        }

        public boolean isExpired(Instant now) {
            return !now.isBefore(expiresAt);
        }
    }

    private final ConcurrentHashMap<String, Lease> activeLeases = new ConcurrentHashMap<>();

    public Optional<Lease> tryAcquire(
            String jobName,
            long tenantId,
            String ownerToken,
            Duration leaseDuration,
            Instant now
    ) {
        if (jobName == null || jobName.isBlank()) {
            throw new IllegalArgumentException("jobName must not be blank");
        }
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        if (ownerToken == null || ownerToken.isBlank()) {
            throw new IllegalArgumentException("ownerToken must not be blank");
        }
        Objects.requireNonNull(leaseDuration, "leaseDuration must not be null");
        if (leaseDuration.isZero() || leaseDuration.isNegative()) {
            throw new IllegalArgumentException("leaseDuration must be positive");
        }
        Objects.requireNonNull(now, "now must not be null");

        String key = "job:" + jobName.trim() + ":t:" + tenantId;
        Lease candidate = new Lease(key, ownerToken.trim(), now.plus(leaseDuration));
        AtomicBoolean acquired = new AtomicBoolean(false);

        activeLeases.compute(key, (k, existing) -> {
            if (existing == null || existing.isExpired(now)) {
                acquired.set(true);
                return candidate;
            }
            return existing;
        });

        return acquired.get() ? Optional.of(candidate) : Optional.empty();
    }

    public boolean release(Lease lease) {
        Objects.requireNonNull(lease, "lease must not be null");
        AtomicBoolean released = new AtomicBoolean(false);
        activeLeases.computeIfPresent(lease.key(), (k, existing) -> {
            if (existing.ownerToken().equals(lease.ownerToken())) {
                released.set(true);
                return null;
            }
            return existing;
        });
        return released.get();
    }

    public JobResult runExclusive(
            JobExecutionContext context,
            Duration leaseDuration,
            ManagedJobHandler handler
    ) {
        Objects.requireNonNull(context, "context must not be null");
        Objects.requireNonNull(handler, "handler must not be null");

        Optional<Lease> lease = tryAcquire(
                context.jobName(),
                context.tenantId(),
                context.ownerId(),
                leaseDuration,
                context.startedAt()
        );
        if (lease.isEmpty()) {
            return JobResult.skippedOverlap(
                    "Job already running for " + context.leaseKey(),
                    context.startedAt()
            );
        }
        try {
            return handler.execute(context);
        } finally {
            release(lease.get());
        }
    }
}
