package cc.ivera.alop.framework.lock;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class InMemoryDistributedLockClientTest {

    @Test
    void lockLeaseCloseIsIdempotentAndTracksExpiryAndFenceToken() {
        Instant base = Instant.parse("2026-12-23T05:00:00Z");
        Instant expiresAt = base.plusSeconds(10);
        AtomicInteger releaseCalls = new AtomicInteger();

        LockLease lease = new LockLease(" lock:1 ", " owner-1 ", 7L, expiresAt, releaseCalls::incrementAndGet);
        assertEquals("lock:1", lease.key());
        assertEquals("owner-1", lease.ownerToken());
        assertEquals(7L, lease.fenceToken());
        assertTrue(lease.supersedes(6L));
        assertFalse(lease.supersedes(7L));
        assertFalse(lease.supersedes(8L));
        assertFalse(lease.isExpired(expiresAt.minusMillis(1)));
        assertTrue(lease.isExpired(expiresAt));
        assertFalse(lease.isReleased());

        lease.close();
        lease.close();
        assertTrue(lease.isReleased());
        assertEquals(1, releaseCalls.get());

        assertThrows(NullPointerException.class, () -> lease.isExpired(null));
        assertThrows(IllegalArgumentException.class, () -> new LockLease(" ", "o", expiresAt, () -> {}));
        assertThrows(IllegalArgumentException.class, () -> new LockLease("k", "", expiresAt, () -> {}));
        assertThrows(IllegalArgumentException.class, () -> new LockLease("k", "o", 0L, expiresAt, () -> {}));
        assertThrows(IllegalArgumentException.class, () -> new LockLease("k", "o", -3L, expiresAt, () -> {}));
        assertThrows(NullPointerException.class, () -> new LockLease("k", "o", null, () -> {}));
        assertThrows(NullPointerException.class, () -> new LockLease("k", "o", expiresAt, null));
    }

    @Test
    void clientEnforcesExclusiveOwnershipMonotonicFenceTokensAndAutoRelease() {
        InMemoryDistributedLockClient client = new InMemoryDistributedLockClient();
        Duration ttl = Duration.ofSeconds(30);

        try (LockLease lease1 = client.tryAcquire("alop:t:1:room:10", "owner-a", ttl).orElseThrow()) {
            assertEquals(1L, lease1.fenceToken());
            assertTrue(client.tryAcquire("alop:t:1:room:10", "owner-b", ttl).isEmpty());
            LockLease otherKeyLease = client.tryAcquire("alop:t:2:room:10", "owner-b", ttl).orElseThrow();
            assertEquals(1L, otherKeyLease.fenceToken());
            otherKeyLease.close();
            assertFalse(client.release("alop:t:1:room:10", "owner-b"));
            assertFalse(lease1.isReleased());
        }

        assertFalse(client.release("alop:t:1:room:10", "owner-a"));
        try (LockLease lease2 = client.tryAcquire("alop:t:1:room:10", "owner-b", ttl).orElseThrow()) {
            assertEquals(2L, lease2.fenceToken());
        }

        AtomicLong observedFence = new AtomicLong();
        assertTrue(client.runIfAcquiredFenced("alop:t:1:room:10", "owner-c", ttl, observedFence::set));
        assertEquals(3L, observedFence.get());
    }

    @Test
    void sameOwnerStaleFenceCannotReleaseOrRenewNewerLeaseAndDownstreamTrackerFencesZombieWrite() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-23T05:00:00Z"));
        InMemoryDistributedLockClient client = new InMemoryDistributedLockClient(clock);
        Duration ttl = Duration.ofSeconds(10);

        // Pod A acquires lease1 (fence=1), then experiences a 12s GC pause (> 10s TTL)
        LockLease staleLease = client.tryAcquire("job:lock", "pod-same", ttl).orElseThrow();
        assertEquals(1L, staleLease.fenceToken());

        clock.advance(Duration.ofSeconds(12));

        // Same pod identity (or restarted pod with same hostname) re-acquires lease2 (fence=2)
        LockLease activeLease = client.tryAcquire("job:lock", "pod-same", ttl).orElseThrow();
        assertEquals(2L, activeLease.fenceToken());
        assertTrue(client.tryAdvanceFence("payout:batch:100", activeLease.fenceToken()));
        assertEquals(2L, client.currentFence("payout:batch:100"));

        // Zombie thread with fence=1 wakes up: renew, close, and downstream resource write MUST all be rejected!
        assertFalse(client.renew(staleLease, ttl));
        assertFalse(client.release("job:lock", "pod-same", staleLease.fenceToken()));
        staleLease.close();
        assertFalse(client.tryAdvanceFence("payout:batch:100", staleLease.fenceToken()));
        assertEquals(2L, client.currentFence("payout:batch:100"));

        // Active lease (fence=2) is still held and can renew & release cleanly
        assertTrue(client.tryAcquire("job:lock", "intruder", ttl).isEmpty());
        assertTrue(client.renew(activeLease, Duration.ofSeconds(20)));
        activeLease.close();
        assertTrue(client.tryAcquire("job:lock", "pod-next", ttl).isPresent());
    }

    @Test
    void clientRejectsInvalidArguments() {
        assertThrows(NullPointerException.class, () -> new InMemoryDistributedLockClient(null));
        InMemoryDistributedLockClient client = new InMemoryDistributedLockClient();
        assertThrows(IllegalArgumentException.class, () -> client.tryAcquire(" ", "owner", Duration.ofSeconds(1)));
        assertThrows(IllegalArgumentException.class, () -> client.tryAcquire("key", null, Duration.ofSeconds(1)));
        assertThrows(NullPointerException.class, () -> client.tryAcquire("key", "owner", null));
        assertThrows(IllegalArgumentException.class, () -> client.tryAcquire("key", "owner", Duration.ZERO));
        assertThrows(IllegalArgumentException.class, () -> client.tryAcquire("key", "owner", Duration.ofSeconds(-5)));
        assertThrows(IllegalArgumentException.class, () -> client.release("", "owner"));
        assertThrows(IllegalArgumentException.class, () -> client.release("key", " "));
        assertThrows(IllegalArgumentException.class, () -> client.release("key", "owner", 0L));
        assertThrows(IllegalArgumentException.class, () -> client.tryAdvanceFence(" ", 1L));
        assertThrows(IllegalArgumentException.class, () -> client.tryAdvanceFence("res", 0L));
    }

    private static final class MutableClock extends Clock {
        private Instant current;

        private MutableClock(Instant initial) {
            this.current = initial;
        }

        private void advance(Duration duration) {
            this.current = this.current.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return current;
        }
    }
}
