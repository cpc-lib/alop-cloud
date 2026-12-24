package com.company.alop.framework.lock;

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
}
