package cc.ivera.alop.framework.lock;

import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * Non-blocking, lease-based distributed lock contract with monotonic {@code fence_token} issuance.
 * Acquisitions always carry a bounded TTL and issue a strictly increasing {@link LockLease#fenceToken()},
 * while lease-scoped releases and renewals fence on both {@code ownerToken} and {@code fenceToken}.
 */
public interface DistributedLockClient {

    /** Minimum sliding retention (24 hours) for automatic per-lock high-water-mark fence tracking. */
    Duration MIN_FENCE_RETENTION = Duration.ofHours(24);

    /**
     * Attempts to acquire a lock immediately without blocking indefinitely, issuing a new
     * monotonically increasing {@link LockLease#fenceToken()} when acquired.
     */
    Optional<LockLease> tryAcquire(String key, String ownerToken, Duration leaseDuration);

    /**
     * Releases the lock only if the current holder matches {@code ownerToken}.
     */
    boolean release(String key, String ownerToken);

    /**
     * Releases the lock only if the current holder matches both {@code ownerToken} and {@code fenceToken}.
     */
    default boolean release(String key, String ownerToken, long fenceToken) {
        if (fenceToken <= 0L) {
            throw new IllegalArgumentException("fenceToken must be positive");
        }
        return release(key, ownerToken);
    }

    /**
     * Extends the active lock TTL only if {@code ownerToken} still owns the lock.
     */
    default boolean renew(String key, String ownerToken, Duration leaseDuration) {
        return false;
    }

    /**
     * Extends the active lock TTL only if both {@code ownerToken} and {@code fenceToken} still match
     * the active lock holder.
     */
    default boolean renew(String key, String ownerToken, long fenceToken, Duration leaseDuration) {
        if (fenceToken <= 0L) {
            throw new IllegalArgumentException("fenceToken must be positive");
        }
        return renew(key, ownerToken, leaseDuration);
    }

    /**
     * Extends the active lock TTL for {@code lease} fencing on both {@link LockLease#ownerToken()}
     * and {@link LockLease#fenceToken()}.
     */
    default boolean renew(LockLease lease, Duration leaseDuration) {
        Objects.requireNonNull(lease, "lease must not be null");
        if (lease.isReleased()) {
            return false;
        }
        return renew(lease.key(), lease.ownerToken(), lease.fenceToken(), leaseDuration);
    }

    /**
     * Checks whether {@code fenceToken} is still the latest high-water mark for {@code key} when
     * this client implements {@link FencingTokenTracker} (always {@code true} for custom minimal stubs).
     */
    default boolean isFenceCurrent(String key, long fenceToken) {
        if (fenceToken <= 0L) {
            return false;
        }
        if (this instanceof FencingTokenTracker tracker) {
            return tracker.isFenceCurrent(key, fenceToken);
        }
        return true;
    }

    /**
     * Attempts a non-blocking lease acquisition and executes {@code action} only if acquired
     * and not overtaken by a newer {@code fence_token}, releasing via {@link LockLease#close()}.
     *
     * @return {@code true} if the lease was acquired, passed fencing validation, and {@code action} executed.
     */
    default boolean runIfAcquired(String key, String ownerToken, Duration leaseDuration, Runnable action) {
        Objects.requireNonNull(action, "action must not be null");
        return runWithLease(key, ownerToken, leaseDuration, lease -> action.run());
    }

    /**
     * Attempts a non-blocking lease acquisition, validates that the issued {@code fence_token}
     * advances the lock's high-water mark, and invokes {@code fencedAction} with the strictly
     * monotonic {@link LockLease#fenceToken()}, releasing via {@link LockLease#close()}.
     */
    default boolean runIfAcquiredFenced(
            String key, String ownerToken, Duration leaseDuration, LongConsumer fencedAction) {
        Objects.requireNonNull(fencedAction, "fencedAction must not be null");
        return runWithLease(key, ownerToken, leaseDuration, lease -> fencedAction.accept(lease.fenceToken()));
    }

    /**
     * Attempts a non-blocking lease acquisition, automatically advances and validates the lock's
     * {@code fence_token} high-water mark when backed by {@link FencingTokenTracker} (rejecting
     * threads stalled in a GC pause past TTL right after {@link #tryAcquire}), and passes the
     * {@link LockLease} to {@code leaseConsumer}.
     */
    default boolean runWithLease(
            String key, String ownerToken, Duration leaseDuration, Consumer<LockLease> leaseConsumer) {
        Objects.requireNonNull(leaseConsumer, "leaseConsumer must not be null");
        Optional<LockLease> lease = tryAcquire(key, ownerToken, leaseDuration);
        if (lease.isEmpty()) {
            return false;
        }
        try (LockLease held = lease.get()) {
            if (this instanceof FencingTokenTracker tracker) {
                long ttlMs = leaseDuration == null ? 1_000L : Math.max(1L, leaseDuration.toMillis());
                Duration retention = Duration.ofMillis(
                        Math.max(ttlMs * 60L, MIN_FENCE_RETENTION.toMillis()));
                if (!tracker.tryAdvanceFence(held.key(), held.fenceToken(), retention)) {
                    return false;
                }
            }
            leaseConsumer.accept(held);
            return true;
        }
    }
}
