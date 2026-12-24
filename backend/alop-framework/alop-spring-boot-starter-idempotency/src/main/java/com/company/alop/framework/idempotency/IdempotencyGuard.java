package com.company.alop.framework.idempotency;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * Contract for atomic idempotency acquisition, replay detection, and payload conflict detection.
 */
public interface IdempotencyGuard {

    enum Decision {
        ACQUIRED,
        REPLAY,
        CONFLICT
    }

    record CheckResult(Decision decision, IdempotencyRecord record) {
        public boolean acquired() {
            return decision == Decision.ACQUIRED;
        }

        public boolean isReplay() {
            return decision == Decision.REPLAY;
        }

        public boolean isConflict() {
            return decision == Decision.CONFLICT;
        }
    }

    CheckResult tryAcquire(IdempotencyKey key, String payloadHash, Instant now, Duration ttl);

    Optional<IdempotencyRecord> complete(IdempotencyKey key, String resultReference, Instant now);

    Optional<IdempotencyRecord> fail(IdempotencyKey key, String errorReference, Instant now);

    Optional<IdempotencyRecord> find(IdempotencyKey key);
}
