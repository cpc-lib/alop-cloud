package com.company.alop.framework.lock;

import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Auto-closeable lease representing ownership of a distributed lock.
 * Calling {@link #close()} is idempotent and releases the lock only for the owning token.
 */
public final class LockLease implements AutoCloseable {

    private final String key;
    private final String ownerToken;
    private final Instant expiresAt;
    private final Runnable onRelease;
    private final AtomicBoolean released = new AtomicBoolean(false);

    public LockLease(String key, String ownerToken, Instant expiresAt, Runnable onRelease) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank");
        }
        if (ownerToken == null || ownerToken.isBlank()) {
            throw new IllegalArgumentException("ownerToken must not be blank");
        }
        this.key = key.trim();
        this.ownerToken = ownerToken.trim();
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        this.onRelease = Objects.requireNonNull(onRelease, "onRelease must not be null");
    }

    public String key() {
        return key;
    }

    public String ownerToken() {
        return ownerToken;
    }

    public Instant expiresAt() {
        return expiresAt;
    }

    public boolean isExpired(Instant now) {
        Objects.requireNonNull(now, "now must not be null");
        return !now.isBefore(expiresAt);
    }

    public boolean isReleased() {
        return released.get();
    }

    @Override
    public void close() {
        if (released.compareAndSet(false, true)) {
            onRelease.run();
        }
    }
}
