package cc.ivera.alop.framework.lock;

import java.time.Duration;
import java.util.Optional;

/**
 * Non-blocking, lease-based distributed lock contract.
 * Acquisitions always carry a bounded TTL and releases require the matching owner token.
 */
public interface DistributedLockClient {

    /**
     * Attempts to acquire a lock immediately without blocking indefinitely.
     */
    Optional<LockLease> tryAcquire(String key, String ownerToken, Duration leaseDuration);

    /**
     * Releases the lock only if the current holder matches {@code ownerToken}.
     */
    boolean release(String key, String ownerToken);

    /**
     * Attempts a non-blocking lease acquisition and executes {@code action} only if acquired,
     * releasing the lease automatically via {@link LockLease#close()} when done.
     *
     * @return {@code true} if the lease was acquired and {@code action} executed, {@code false} if already held.
     */
    default boolean runIfAcquired(String key, String ownerToken, Duration leaseDuration, Runnable action) {
        Optional<LockLease> lease = tryAcquire(key, ownerToken, leaseDuration);
        if (lease.isEmpty()) {
            return false;
        }
        try (LockLease held = lease.get()) {
            action.run();
            return true;
        }
    }
}
