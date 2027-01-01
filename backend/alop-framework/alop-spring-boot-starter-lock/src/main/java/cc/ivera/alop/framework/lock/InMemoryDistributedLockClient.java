package cc.ivera.alop.framework.lock;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Thread-safe in-memory {@link DistributedLockClient} and {@link FencingTokenTracker} suitable for
 * single-node local use and deterministic unit tests.
 */
public final class InMemoryDistributedLockClient implements DistributedLockClient, FencingTokenTracker {

    private record Entry(String ownerToken, long fenceToken, Instant expiresAt) {
        boolean isExpired(Instant now) {
            return !now.isBefore(expiresAt);
        }
    }

    private final Clock clock;
    private final ConcurrentHashMap<String, Entry> locks = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicLong> fenceSequences = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, AtomicLong> resourceFences = new ConcurrentHashMap<>();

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
        requirePositiveDuration(leaseDuration);

        Instant now = clock.instant();
        Instant expiresAt = now.plus(leaseDuration);
        AtomicLong issuedFence = new AtomicLong(0L);

        locks.compute(normalizedKey, (k, existing) -> {
            if (existing == null || existing.isExpired(now)) {
                long nextFence = fenceSequences
                        .computeIfAbsent(k, ignored -> new AtomicLong(0L))
                        .incrementAndGet();
                issuedFence.set(nextFence);
                return new Entry(normalizedOwner, nextFence, expiresAt);
            }
            return existing;
        });

        long fenceToken = issuedFence.get();
        if (fenceToken <= 0L) {
            return Optional.empty();
        }
        return Optional.of(new LockLease(
                normalizedKey,
                normalizedOwner,
                fenceToken,
                expiresAt,
                () -> release(normalizedKey, normalizedOwner, fenceToken)
        ));
    }

    @Override
    public boolean release(String key, String ownerToken) {
        return releaseInternal(key, ownerToken, 0L);
    }

    @Override
    public boolean release(String key, String ownerToken, long fenceToken) {
        if (fenceToken <= 0L) {
            throw new IllegalArgumentException("fenceToken must be positive");
        }
        return releaseInternal(key, ownerToken, fenceToken);
    }

    private boolean releaseInternal(String key, String ownerToken, long expectedFenceToken) {
        String normalizedKey = requireNonBlank(key, "key");
        String normalizedOwner = requireNonBlank(ownerToken, "ownerToken");
        AtomicBoolean released = new AtomicBoolean(false);

        locks.computeIfPresent(normalizedKey, (k, existing) -> {
            if (existing.ownerToken().equals(normalizedOwner)
                    && (expectedFenceToken <= 0L || existing.fenceToken() == expectedFenceToken)) {
                released.set(true);
                return null;
            }
            return existing;
        });

        return released.get();
    }

    @Override
    public boolean renew(String key, String ownerToken, Duration leaseDuration) {
        return renewInternal(key, ownerToken, 0L, leaseDuration);
    }

    @Override
    public boolean renew(String key, String ownerToken, long fenceToken, Duration leaseDuration) {
        if (fenceToken <= 0L) {
            throw new IllegalArgumentException("fenceToken must be positive");
        }
        return renewInternal(key, ownerToken, fenceToken, leaseDuration);
    }

    private boolean renewInternal(
            String key, String ownerToken, long expectedFenceToken, Duration leaseDuration) {
        String normalizedKey = requireNonBlank(key, "key");
        String normalizedOwner = requireNonBlank(ownerToken, "ownerToken");
        requirePositiveDuration(leaseDuration);

        Instant now = clock.instant();
        Instant newExpiresAt = now.plus(leaseDuration);
        AtomicBoolean renewed = new AtomicBoolean(false);

        locks.computeIfPresent(normalizedKey, (k, existing) -> {
            if (!existing.isExpired(now)
                    && existing.ownerToken().equals(normalizedOwner)
                    && (expectedFenceToken <= 0L || existing.fenceToken() == expectedFenceToken)) {
                renewed.set(true);
                return new Entry(existing.ownerToken(), existing.fenceToken(), newExpiresAt);
            }
            return existing;
        });

        return renewed.get();
    }

    @Override
    public boolean tryAdvanceFence(String resourceKey, long fenceToken) {
        String normalizedResource = requireNonBlank(resourceKey, "resourceKey");
        if (fenceToken <= 0L) {
            throw new IllegalArgumentException("fenceToken must be positive");
        }
        AtomicLong highWaterMark = resourceFences.computeIfAbsent(normalizedResource, k -> new AtomicLong(0L));
        while (true) {
            long current = highWaterMark.get();
            if (fenceToken <= current) {
                return false;
            }
            if (highWaterMark.compareAndSet(current, fenceToken)) {
                return true;
            }
        }
    }

    @Override
    public long currentFence(String resourceKey) {
        String normalizedResource = requireNonBlank(resourceKey, "resourceKey");
        AtomicLong highWaterMark = resourceFences.get(normalizedResource);
        return highWaterMark == null ? 0L : highWaterMark.get();
    }

    @Override
    public boolean isFenceCurrent(String resourceKey, long fenceToken) {
        return fenceToken > 0L && fenceToken >= currentFence(resourceKey);
    }

    private static void requirePositiveDuration(Duration leaseDuration) {
        Objects.requireNonNull(leaseDuration, "leaseDuration must not be null");
        if (leaseDuration.isZero() || leaseDuration.isNegative()) {
            throw new IllegalArgumentException("leaseDuration must be positive");
        }
    }

    private static String requireNonBlank(String value, String field) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(field + " must not be blank");
        }
        return value.trim();
    }
}
