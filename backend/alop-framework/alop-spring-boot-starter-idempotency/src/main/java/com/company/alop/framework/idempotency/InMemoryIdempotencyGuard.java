package com.company.alop.framework.idempotency;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Thread-safe in-memory {@link IdempotencyGuard} supporting atomic put-if-absent,
 * replay detection, and conflict detection on payload hash mismatch.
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
            if (existing == null || existing.isExpired(now)) {
                IdempotencyRecord created = new IdempotencyRecord(
                        key,
                        normalizedHash,
                        IdempotencyRecord.Status.PROCESSING,
                        "",
                        now,
                        now.plus(ttl)
                );
                outcome.set(new CheckResult(Decision.ACQUIRED, created));
                return created;
            }
            if (existing.matchesPayload(normalizedHash)) {
                outcome.set(new CheckResult(Decision.REPLAY, existing));
            } else {
                outcome.set(new CheckResult(Decision.CONFLICT, existing));
            }
            return existing;
        });

        return outcome.get();
    }

    @Override
    public Optional<IdempotencyRecord> complete(IdempotencyKey key, String resultReference, Instant now) {
        return transition(key, IdempotencyRecord.Status.COMPLETED, resultReference, now);
    }

    @Override
    public Optional<IdempotencyRecord> fail(IdempotencyKey key, String errorReference, Instant now) {
        return transition(key, IdempotencyRecord.Status.FAILED, errorReference, now);
    }

    @Override
    public Optional<IdempotencyRecord> find(IdempotencyKey key) {
        Objects.requireNonNull(key, "key must not be null");
        return Optional.ofNullable(records.get(key.canonical()));
    }

    private Optional<IdempotencyRecord> transition(
            IdempotencyKey key,
            IdempotencyRecord.Status status,
            String reference,
            Instant now
    ) {
        Objects.requireNonNull(key, "key must not be null");
        Objects.requireNonNull(now, "now must not be null");
        IdempotencyRecord updated = records.computeIfPresent(key.canonical(), (canonical, existing) -> {
            if (existing.isExpired(now)) {
                return null;
            }
            return existing.withStatus(status, reference);
        });
        return Optional.ofNullable(updated);
    }
}
