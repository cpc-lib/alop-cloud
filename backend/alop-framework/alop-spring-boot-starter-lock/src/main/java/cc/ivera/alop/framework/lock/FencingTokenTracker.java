package cc.ivera.alop.framework.lock;

import java.time.Duration;

/**
 * Downstream monotonic high-water-mark validator for Martin Kleppmann's distributed lock
 * {@code fence_token} pattern.
 *
 * <p>Even with an atomic Redis lease, a lock holder can suffer a JVM GC pause or network delay
 * longer than its lease TTL. When it wakes up, a second holder may already have acquired a newer
 * lease with a strictly higher {@code fenceToken}. Protected downstream resources call
 * {@link #tryAdvanceFence(String, long)} to atomically accept only strictly increasing
 * {@code fenceToken} values and reject zombie writes from expired lease holders.
 */
public interface FencingTokenTracker {

    /**
     * Atomically advances the high-water mark for {@code resourceKey} to {@code fenceToken} if and
     * only if {@code fenceToken > currentFence(resourceKey)}.
     *
     * @param resourceKey logical identifier of the protected downstream resource
     * @param fenceToken strictly positive fencing token from {@link LockLease#fenceToken()}
     * @return {@code true} if {@code fenceToken} is newer and was recorded; {@code false} if stale or duplicate
     */
    boolean tryAdvanceFence(String resourceKey, long fenceToken);

    /**
     * Atomically advances the high-water mark for {@code resourceKey} with a bounded retention TTL
     * when supported by the backing store.
     */
    default boolean tryAdvanceFence(String resourceKey, long fenceToken, Duration retentionTtl) {
        if (retentionTtl == null || retentionTtl.isZero() || retentionTtl.isNegative()) {
            throw new IllegalArgumentException("retentionTtl must be positive");
        }
        return tryAdvanceFence(resourceKey, fenceToken);
    }

    /**
     * Returns the highest {@code fenceToken} accepted so far for {@code resourceKey}, or {@code 0L} if none.
     */
    long currentFence(String resourceKey);

    /**
     * Returns {@code true} iff {@code fenceToken} has not been superseded by a newer lock holder
     * on {@code resourceKey} ({@code fenceToken > 0 && fenceToken >= currentFence(resourceKey)}).
     * Useful for mid-batch checkpoints inside multi-step background jobs.
     */
    default boolean isFenceCurrent(String resourceKey, long fenceToken) {
        if (fenceToken <= 0L) {
            return false;
        }
        return fenceToken >= currentFence(resourceKey);
    }
}
