package com.company.alop.framework.lock;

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
import org.junit.jupiter.api.Test;

class InMemoryDistributedLockClientTest {

    @Test
    void lockLeaseCloseIsIdempotentAndTracksExpiry() {
        Instant base = Instant.parse("2026-12-23T05:00:00Z");
        Instant expiresAt = base.plusSeconds(10);
        AtomicInteger releaseCalls = new AtomicInteger();

        LockLease lease = new LockLease(" lock:1 ", " owner-1 ", expiresAt, releaseCalls::incrementAndGet);
        assertEquals("lock:1", lease.key());
        assertEquals("owner-1", lease.ownerToken());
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
        assertThrows(NullPointerException.class, () -> new LockLease("k", "o", null, () -> {}));
        assertThrows(NullPointerException.class, () -> new LockLease("k", "o", expiresAt, null));
    }

    @Test
    void clientEnforcesExclusiveOwnershipAndAllowsAutoRelease() {
        InMemoryDistributedLockClient client = new InMemoryDistributedLockClient();
        Duration ttl = Duration.ofSeconds(30);

        try (LockLease lease = client.tryAcquire("alop:t:1:room:10", "owner-a", ttl).orElseThrow()) {
            assertTrue(client.tryAcquire("alop:t:1:room:10", "owner-b", ttl).isEmpty());
            assertTrue(client.tryAcquire("alop:t:2:room:10", "owner-b", ttl).isPresent());
            assertFalse(client.release("alop:t:1:room:10", "owner-b"));
            assertFalse(lease.isReleased());
        }

        assertFalse(client.release("alop:t:1:room:10", "owner-a"));
        assertTrue(client.tryAcquire("alop:t:1:room:10", "owner-b", ttl).isPresent());
    }

    @Test
    void expiredLeaseCanBeReacquiredWithoutOldOwnerReleasingNewHolder() {
        MutableClock clock = new MutableClock(Instant.parse("2026-12-23T05:00:00Z"));
        InMemoryDistributedLockClient client = new InMemoryDistributedLockClient(clock);
        Duration ttl = Duration.ofSeconds(10);

        Optional<LockLease> first = client.tryAcquire("job:lock", "owner-1", ttl);
        assertTrue(first.isPresent());

        clock.advance(Duration.ofSeconds(9));
        assertTrue(client.tryAcquire("job:lock", "owner-2", ttl).isEmpty());

        clock.advance(Duration.ofSeconds(1));
        Optional<LockLease> second = client.tryAcquire("job:lock", "owner-2", ttl);
        assertTrue(second.isPresent());

        assertFalse(client.release("job:lock", "owner-1"));
        assertTrue(client.tryAcquire("job:lock", "owner-3", ttl).isEmpty());
        assertTrue(client.release("job:lock", "owner-2"));
        assertTrue(client.tryAcquire("job:lock", "owner-3", ttl).isPresent());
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
