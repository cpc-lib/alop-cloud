package cc.ivera.alop.framework.lock;

import java.time.Instant;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Auto-closeable lease representing ownership of a distributed lock paired with a strictly
 * monotonically increasing {@code fenceToken} ({@code > 0}).
 *
 * <p>Calling {@link #close()} is idempotent and releases the lock only when both the owning
 * {@code ownerToken} and {@code fenceToken} still match the active lock holder.
 */
public final class LockLease implements AutoCloseable {

    private final String key;
    private final String ownerToken;
    private final long fenceToken;
    private final Instant expiresAt;
    private final Runnable onRelease;
    private final AtomicBoolean released = new AtomicBoolean(false);

    public LockLease(String key, String ownerToken, Instant expiresAt, Runnable onRelease) {
        this(key, ownerToken, 1L, expiresAt, onRelease);
    }

    public LockLease(
            String key,
            String ownerToken,
            long fenceToken,
            Instant expiresAt,
            Runnable onRelease) {
        if (key == null || key.isBlank()) {
            throw new IllegalArgumentException("key must not be blank");
        }
        if (ownerToken == null || ownerToken.isBlank()) {
            throw new IllegalArgumentException("ownerToken must not be blank");
        }
        if (fenceToken <= 0L) {
            throw new IllegalArgumentException("fenceToken must be positive");
        }
        this.key = key.trim();
        this.ownerToken = ownerToken.trim();
        this.fenceToken = fenceToken;
        this.expiresAt = Objects.requireNonNull(expiresAt, "expiresAt must not be null");
        this.onRelease = Objects.requireNonNull(onRelease, "onRelease must not be null");
    }

    public String key() {
        return key;
    }

    public String ownerToken() {
        return ownerToken;
    }

    /**
     * Strictly monotonically increasing fencing token ({@code 1, 2, 3, ...}) issued atomically
     * upon lock acquisition. Downstream storage or {@link FencingTokenTracker} instances must
     * reject mutations carrying a {@code fenceToken <= lastAcceptedFenceToken}.
     */
    public long fenceToken() {
        return fenceToken;
    }

    /**
     * Returns {@code true} iff this lease's {@link #fenceToken()} strictly supersedes
     * {@code lastSeenFenceToken}.
     */
    public boolean supersedes(long lastSeenFenceToken) {
        return fenceToken > lastSeenFenceToken;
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
