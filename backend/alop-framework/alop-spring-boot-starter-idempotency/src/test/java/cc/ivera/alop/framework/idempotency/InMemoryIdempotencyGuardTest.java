package cc.ivera.alop.framework.idempotency;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Duration;
import java.time.Instant;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class InMemoryIdempotencyGuardTest {

    private static final Instant BASE_TIME = Instant.parse("2026-12-23T05:00:00Z");

    @Test
    void idempotencyKeyValidatesAndFormatsCanonicalKey() {
        IdempotencyKey key = new IdempotencyKey(12L, " payment ", " req-001 ");
        assertEquals("payment", key.scope());
        assertEquals("req-001", key.key());
        assertEquals("tenant:12:payment:req-001", key.canonical());

        assertThrows(IllegalArgumentException.class, () -> new IdempotencyKey(0L, "scope", "key"));
        assertThrows(IllegalArgumentException.class, () -> new IdempotencyKey(-1L, "scope", "key"));
        assertThrows(IllegalArgumentException.class, () -> new IdempotencyKey(1L, " ", "key"));
        assertThrows(IllegalArgumentException.class, () -> new IdempotencyKey(1L, "scope", null));
    }

    @Test
    void idempotencyRecordChecksExpiryPayloadAndImmutableTransitions() {
        IdempotencyKey key = new IdempotencyKey(1L, "order", "k1");
        Instant expiresAt = BASE_TIME.plusSeconds(60);
        IdempotencyRecord record = new IdempotencyRecord(
                key, " hash-abc ", IdempotencyRecord.Status.PROCESSING, null, BASE_TIME, expiresAt);

        assertEquals("hash-abc", record.payloadHash());
        assertEquals("", record.resultReference());
        assertFalse(record.isExpired(expiresAt.minusMillis(1)));
        assertTrue(record.isExpired(expiresAt));
        assertTrue(record.isExpired(expiresAt.plusSeconds(1)));
        assertThrows(NullPointerException.class, () -> record.isExpired(null));

        assertTrue(record.matchesPayload("hash-abc"));
        assertTrue(record.matchesPayload(" hash-abc "));
        assertFalse(record.matchesPayload("hash-xyz"));
        assertFalse(record.matchesPayload(null));

        IdempotencyRecord completed = record.withStatus(IdempotencyRecord.Status.COMPLETED, " res-1 ");
        assertEquals(IdempotencyRecord.Status.PROCESSING, record.status());
        assertEquals(IdempotencyRecord.Status.COMPLETED, completed.status());
        assertEquals("res-1", completed.resultReference());

        assertThrows(IllegalArgumentException.class, () ->
                new IdempotencyRecord(key, " ", IdempotencyRecord.Status.PROCESSING, "", BASE_TIME, expiresAt));
        assertThrows(IllegalArgumentException.class, () ->
                new IdempotencyRecord(key, "hash", IdempotencyRecord.Status.PROCESSING, "", BASE_TIME, BASE_TIME));
        assertThrows(IllegalArgumentException.class, () ->
                new IdempotencyRecord(key, "hash", IdempotencyRecord.Status.PROCESSING, "", BASE_TIME, BASE_TIME.minusSeconds(1)));
    }

    @Test
    void tryAcquireHandlesAcquireReplayConflictAndExpiry() {
        InMemoryIdempotencyGuard guard = new InMemoryIdempotencyGuard();
        IdempotencyKey key = new IdempotencyKey(1L, "billing", "inv-1");
        Duration ttl = Duration.ofMinutes(5);

        IdempotencyGuard.CheckResult first = guard.tryAcquire(key, "hash-a", BASE_TIME, ttl);
        assertTrue(first.acquired());
        assertFalse(first.isInProgress());
        assertFalse(first.isReplay());
        assertFalse(first.isConflict());
        assertEquals(IdempotencyRecord.Status.PROCESSING, first.record().status());

        IdempotencyGuard.CheckResult inProgress = guard.tryAcquire(key, " hash-a ", BASE_TIME.plusSeconds(10), ttl);
        assertTrue(inProgress.isInProgress());
        assertFalse(inProgress.isReplay());
        assertEquals(first.record(), inProgress.record());

        IdempotencyGuard.CheckResult conflict = guard.tryAcquire(key, "hash-b", BASE_TIME.plusSeconds(20), ttl);
        assertTrue(conflict.isConflict());
        assertEquals("hash-a", conflict.record().payloadHash());

        assertTrue(guard.complete(key, first.record().executionToken(), "res-a", BASE_TIME.plusSeconds(25)).isPresent());
        IdempotencyGuard.CheckResult replay = guard.tryAcquire(key, "hash-a", BASE_TIME.plusSeconds(30), ttl);
        assertTrue(replay.isReplay());
        assertEquals("res-a", replay.record().resultReference());

        Instant atExpiry = BASE_TIME.plus(ttl);
        IdempotencyGuard.CheckResult reacquired = guard.tryAcquire(key, "hash-b", atExpiry, ttl);
        assertTrue(reacquired.acquired());
        assertEquals("hash-b", reacquired.record().payloadHash());
        assertEquals(atExpiry, reacquired.record().createdAt());

        // Stale execution token from expired first attempt cannot clobber the newly acquired entry.
        assertTrue(guard.complete(key, first.record().executionToken(), "stale-res", atExpiry.plusSeconds(1)).isEmpty());
        assertEquals(IdempotencyRecord.Status.PROCESSING, guard.find(key).orElseThrow().status());

        // FAILED entry can be re-acquired cleanly by a retry without waiting for TTL expiry.
        assertTrue(guard.fail(key, reacquired.record().executionToken(), "transient-err", atExpiry.plusSeconds(2)).isPresent());
        IdempotencyGuard.CheckResult retry = guard.tryAcquire(key, "hash-b", atExpiry.plusSeconds(3), ttl);
        assertTrue(retry.acquired());
        assertEquals(IdempotencyRecord.Status.PROCESSING, retry.record().status());
    }

    @Test
    void guardIsolatesTenantsAndTransitionsStateUntilExpiry() {
        InMemoryIdempotencyGuard guard = new InMemoryIdempotencyGuard();
        IdempotencyKey t1Key = new IdempotencyKey(1L, "payout", "same-key");
        IdempotencyKey t2Key = new IdempotencyKey(2L, "payout", "same-key");
        Duration ttl = Duration.ofSeconds(30);

        assertTrue(guard.tryAcquire(t1Key, "hash-1", BASE_TIME, ttl).acquired());
        assertTrue(guard.tryAcquire(t2Key, "hash-2", BASE_TIME, ttl).acquired());

        Optional<IdempotencyRecord> completed = guard.complete(t1Key, "tx-100", BASE_TIME.plusSeconds(5));
        assertTrue(completed.isPresent());
        assertEquals(IdempotencyRecord.Status.COMPLETED, completed.get().status());
        assertEquals("tx-100", completed.get().resultReference());

        Optional<IdempotencyRecord> failed = guard.fail(t2Key, "err-500", BASE_TIME.plusSeconds(5));
        assertTrue(failed.isPresent());
        assertEquals(IdempotencyRecord.Status.FAILED, failed.get().status());
        assertEquals("err-500", failed.get().resultReference());

        assertTrue(guard.find(t1Key).isPresent());
        assertTrue(guard.complete(new IdempotencyKey(99L, "payout", "missing"), "x", BASE_TIME).isEmpty());

        assertTrue(guard.complete(t1Key, "late", BASE_TIME.plus(ttl)).isEmpty());
        assertTrue(guard.find(t1Key).isEmpty());
    }

    @Test
    void guardRejectsInvalidArguments() {
        InMemoryIdempotencyGuard guard = new InMemoryIdempotencyGuard();
        IdempotencyKey key = new IdempotencyKey(1L, "scope", "key");

        assertThrows(NullPointerException.class, () -> guard.tryAcquire(null, "hash", BASE_TIME, Duration.ofSeconds(10)));
        assertThrows(IllegalArgumentException.class, () -> guard.tryAcquire(key, " ", BASE_TIME, Duration.ofSeconds(10)));
        assertThrows(NullPointerException.class, () -> guard.tryAcquire(key, "hash", null, Duration.ofSeconds(10)));
        assertThrows(IllegalArgumentException.class, () -> guard.tryAcquire(key, "hash", BASE_TIME, Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> guard.tryAcquire(key, "hash", BASE_TIME, Duration.ofSeconds(-1)));
        assertThrows(NullPointerException.class, () -> guard.find(null));
        assertThrows(NullPointerException.class, () -> guard.complete(null, "ref", BASE_TIME));
        assertThrows(NullPointerException.class, () -> guard.fail(key, "ref", null));
    }
}
