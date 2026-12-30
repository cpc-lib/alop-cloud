package cc.ivera.alop.framework.idempotency;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe in-memory {@link IdempotencyGuard} supporting atomic put-if-absent,
 * in-progress detection, replay detection, failed-attempt re-acquisition,
 * execution-token fencing, and payload conflict detection.
 */
public final class InMemoryIdempotencyGuard implements IdempotencyGuard {

    private final ConcurrentHashMap<String, IdempotencyRecord> records = new ConcurrentHashMap<>();

    @Override
    public CheckResult tryAcquire(IdempotencyKey key, String payloadHash, Instant now, Duration ttl) {
        Objects.requireNonNull(key, "key must not be null");
        if (payloadHash == null || payloadHash.isBlank()) {
            throw new IllegalArgumentException("payloadHash must not be blank");
        }
        Objects.requireNonNull(now, "now must not be null");
        if (ttl == null || ttl.isZero() || ttl.isNegative()) {
            throw new IllegalArgumentException("ttl must be positive");
        }

        String normalizedHash = payloadHash.trim();
        AtomicReference<CheckResult> outcome = new AtomicReference<>();

        records.compute(key.canonical(), (canonical, existing) -> {
            if (existing == null || existing.isExpired(now) || existing.status() == IdempotencyRecord.Status.FAILED) {
                IdempotencyRecord created = new IdempotencyRecord(
                        key,
                        normalizedHash,
                        IdempotencyRecord.Status.PROCESSING,
                        "",
                        now,
                        now.plus(ttl),
                        UUID.randomUUID().toString()
                );
                outcome.set(new CheckResult(Decision.ACQUIRED, created));
                return created;
            }
            if (!existing.matchesPayload(normalizedHash)) {
                outcome.set(new CheckResult(Decision.CONFLICT, existing));
            } else if (existing.status() == IdempotencyRecord.Status.PROCESSING) {
                outcome.set(new CheckResult(Decision.IN_PROGRESS, existing));
            } else {
                outcome.set(new CheckResult(Decision.REPLAY, existing));
            }
            return existing;
        });

        return outcome.get();
    }

    @Override
    public Optional<IdempotencyRecord> complete(IdempotencyKey key, String resultReference, Instant now) {
        return transition(key, null, IdempotencyRecord.Status.COMPLETED, resultReference, now);
    }

    @Override
    public Optional<IdempotencyRecord> complete(
            IdempotencyKey key, String executionToken, String resultReference, Instant now) {
        Objects.requireNonNull(executionToken, "executionToken must not be null");
        return transition(key, executionToken, IdempotencyRecord.Status.COMPLETED, resultReference, now);
    }

    @Override
    public Optional<IdempotencyRecord> fail(IdempotencyKey key, String errorReference, Instant now) {
        return transition(key, null, IdempotencyRecord.Status.FAILED, errorReference, now);
    }

    @Override
    public Optional<IdempotencyRecord> fail(
            IdempotencyKey key, String executionToken, String errorReference, Instant now) {
        Objects.requireNonNull(executionToken, "executionToken must not be null");
        return transition(key, executionToken, IdempotencyRecord.Status.FAILED, errorReference, now);
    }

    @Override
    public Optional<IdempotencyRecord> find(IdempotencyKey key) {
        Objects.requireNonNull(key, "key must not be null");
        return Optional.ofNullable(records.get(key.canonical()));
    }

    private Optional<IdempotencyRecord> transition(
            IdempotencyKey key,
            String expectedToken,
            IdempotencyRecord.Status status,
            String reference,
            Instant now
    ) {
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(now, "now must not be null");
        AtomicReference<IdempotencyRecord> result = new AtomicReference<>();
        records.computeIfPresent(key.canonical(), (canonical, existing) -> {
            if (existing.isExpired(now)) {
                return null;
            }
            if (expectedToken != null && !expectedToken.equals(existing.executionToken())) {
                return existing;
            }
            IdempotencyRecord next = existing.withStatus(status, reference);
            result.set(next);
            return next;
        });
        return Optional.ofNullable(result.get());
    }
}
