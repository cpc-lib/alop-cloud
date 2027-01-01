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
     * Attempts a non-blocking lease acquisition and executes {@code action} only if acquired,
     * releasing the lease automatically via {@link LockLease#close()} when done.
     *
     * @return {@code true} if the lease was acquired and {@code action} executed, {@code false} if already held.
     */
    default boolean runIfAcquired(String key, String ownerToken, Duration leaseDuration, Runnable action) {
        Objects.requireNonNull(action, "action must not be null");
        return runWithLease(key, ownerToken, leaseDuration, lease -> action.run());
    }

    /**
     * Attempts a non-blocking lease acquisition and invokes {@code fencedAction} with the strictly
     * monotonic {@link LockLease#fenceToken()} only if acquired, releasing via {@link LockLease#close()}.
     */
    default boolean runIfAcquiredFenced(
            String key, String ownerToken, Duration leaseDuration, LongConsumer fencedAction) {
        Objects.requireNonNull(fencedAction, "fencedAction must not be null");
        return runWithLease(key, ownerToken, leaseDuration, lease -> fencedAction.accept(lease.fenceToken()));
    }

    /**
     * Attempts a non-blocking lease acquisition and passes the full {@link LockLease} (including
     * {@link LockLease#fenceToken()}) to {@code leaseConsumer}, releasing via {@link LockLease#close()}.
     */
    default boolean runWithLease(
            String key, String ownerToken, Duration leaseDuration, Consumer<LockLease> leaseConsumer) {
        Objects.requireNonNull(leaseConsumer, "leaseConsumer must not be null");
        Optional<LockLease> lease = tryAcquire(key, ownerToken, leaseDuration);
        if (lease.isEmpty()) {
            return false;
        }
        try (LockLease held = lease.get()) {
            leaseConsumer.accept(held);
            return true;
        }
    }
}
