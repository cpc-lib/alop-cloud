package com.company.alop.framework.lock;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Thread-safe in-memory {@link DistributedLockClient} suitable for local use and tests.
 */
public final class InMemoryDistributedLockClient implements DistributedLockClient {

    private record Entry(String ownerToken, Instant expiresAt) {
        boolean isExpired(Instant now) {
            return !now.isBefore(expiresAt);
        }
    }

    private final Clock clock;
    private final ConcurrentHashMap<String, Entry> locks = new ConcurrentHashMap<>();

    public InMemoryDistributedLockClient() {
        this(Clock.systemUTC());
    }

    public InMemoryDistributedLockClient(Clock clock) {
        this.clock = Objects.requireNonNull(clock, "clock must not be null");
    }

    @Override
    public Optional<LockLease> tryAcquire(String key, String ownerToken, Duration leaseDuration) {
        String normalizedKey = requireNonBlank(key, "key");
        String normalizedOwner = requireNonBlank(ownerToken, "ownerToken");
        Objects.requireNonNull(leaseDuration, "leaseDuration must not be null");
        if (leaseDuration.isZero() || leaseDuration.isNegative()) {
            throw new IllegalArgumentException("leaseDuration must be positive");
        }

        Instant now = clock.instant();
        Instant expiresAt = now.plus(leaseDuration);
        AtomicBoolean acquired = new AtomicBoolean(false);

        locks.compute(normalizedKey, (k, existing) -> {
            if (existing == null || existing.isExpired(now)) {
                acquired.set(true);
                return new Entry(normalizedOwner, expiresAt);
            }
            return existing;
        });

        if (!acquired.get()) {
            return Optional.empty();
        }
        return Optional.of(new LockLease(
                normalizedKey,
                normalizedOwner,
                expiresAt,
                () -> release(normalizedKey, normalizedOwner)
        ));
    }

    @Override
    public boolean release(String key, String ownerToken) {
        String normalizedKey = requireNonBlank(key, "key");
        String normalizedOwner = requireNonBlank(ownerToken, "ownerToken");
        AtomicBoolean released = new AtomicBoolean(false);

        locks.computeIfPresent(normalizedKey, (k, existing) -> {
            if (existing.ownerToken().equals(normalizedOwner)) {
                released.set(true);
                return null;
            }
            return existing;
        });

        return released.get();
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }
}
