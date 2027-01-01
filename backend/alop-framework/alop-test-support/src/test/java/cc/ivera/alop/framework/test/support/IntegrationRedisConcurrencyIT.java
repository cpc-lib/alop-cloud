package cc.ivera.alop.framework.test.support;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.idempotency.IdempotencyGuard;
import cc.ivera.alop.framework.idempotency.IdempotencyKey;
import cc.ivera.alop.framework.idempotency.IdempotencyRecord;
import cc.ivera.alop.framework.lock.LockLease;
import cc.ivera.alop.framework.redis.RedisDistributedLockClient;
import cc.ivera.alop.framework.redis.RedisIdempotencyGuard;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Real Redis 7 Docker integration tests verifying atomic Lua concurrency and monotonic
 * {@code fence_token} semantics for {@link RedisDistributedLockClient} and {@link RedisIdempotencyGuard}.
 */
class IntegrationRedisConcurrencyIT {

  private static LettuceConnectionFactory connectRedis() {
    String host = System.getProperty("alop.redis.host");
    String port = System.getProperty("alop.redis.port");
    Assumptions.assumeTrue(
        host != null && !host.isBlank() && port != null && !port.isBlank(),
        "Requires Docker Redis system properties (-Dalop.redis.host / -Dalop.redis.port)");
    RedisStandaloneConfiguration cfg = new RedisStandaloneConfiguration(host, Integer.parseInt(port));
    LettuceConnectionFactory cf = new LettuceConnectionFactory(cfg);
    cf.afterPropertiesSet();
    return cf;
  }

  @Test
  void redisDistributedLockEnforcesSingleWinnerMonotonicFenceTokenRenewAndZombieProtection() throws Exception {
    LettuceConnectionFactory cf = connectRedis();
    try {
      StringRedisTemplate template = new StringRedisTemplate(cf);
      template.afterPropertiesSet();
      String prefix = "alop:it:lock:" + UUID.randomUUID().toString().substring(0, 8) + ":";
      RedisDistributedLockClient client = new RedisDistributedLockClient(template, prefix, Clock.systemUTC());

      int threads = 16;
      ExecutorService pool = Executors.newFixedThreadPool(threads);
      CountDownLatch ready = new CountDownLatch(threads);
      CountDownLatch go = new CountDownLatch(1);
      AtomicInteger acquired = new AtomicInteger();
      AtomicReference<LockLease> winnerLease = new AtomicReference<>();

      List<Future<?>> futures = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        final String owner = "10.244.0." + i + ":8080";
        futures.add(pool.submit(() -> {
          ready.countDown();
          try {
            go.await();
            Optional<LockLease> lease = client.tryAcquire("job:unknown:race", owner, Duration.ofSeconds(5));
            if (lease.isPresent()) {
              acquired.incrementAndGet();
              winnerLease.set(lease.get());
            }
          } catch (Exception ignored) {
          }
        }));
      }
      ready.await();
      go.countDown();
      for (Future<?> f : futures) {
        f.get();
      }
      pool.shutdown();

      assertEquals(1, acquired.get(), "Strictly 1 of 16 concurrent pods may acquire the Redis lock");
      LockLease lease1 = winnerLease.get();
      assertEquals(1L, lease1.fenceToken());

      // Wrong owner cannot release or renew
      assertFalse(client.release("job:unknown:race", "intruder-pod"));
      assertFalse(client.renew("job:unknown:race", "intruder-pod", Duration.ofSeconds(10)));
      // Active owner with matching fenceToken=1 can renew and release
      assertTrue(client.renew(lease1, Duration.ofSeconds(10)));
      lease1.close();

      // After close, next acquisition receives strictly higher fenceToken=2
      LockLease lease2 = client.tryAcquire("job:unknown:race", "10.244.1.9:8080", Duration.ofMillis(200)).orElseThrow();
      assertEquals(2L, lease2.fenceToken());

      // After TTL expiry without explicit release, SAME owner identity re-acquires with fenceToken=3
      Thread.sleep(280L);
      LockLease lease3 = client.tryAcquire("job:unknown:race", "10.244.1.9:8080", Duration.ofSeconds(5)).orElseThrow();
      assertEquals(3L, lease3.fenceToken());
      assertTrue(lease3.supersedes(lease2.fenceToken()));

      // Zombie lease2 (EVEN WITH IDENTICAL ownerToken "10.244.1.9:8080") MUST fail renew & close due to fenceToken mismatch!
      assertFalse(client.renew(lease2, Duration.ofSeconds(10)));
      assertFalse(client.release("job:unknown:race", "10.244.1.9:8080", lease2.fenceToken()));
      lease2.close();
      assertTrue(client.tryAcquire("job:unknown:race", "pod-blocked", Duration.ofSeconds(5)).isEmpty());

      // Kleppmann downstream resource fencing on real Redis 7: fence=3 advances, stale fence=2 is rejected
      assertTrue(client.tryAdvanceFence("payout:batch:77", lease3.fenceToken(), Duration.ofMinutes(2)));
      assertEquals(3L, client.currentFence("payout:batch:77"));
      assertFalse(client.tryAdvanceFence("payout:batch:77", lease2.fenceToken(), Duration.ofMinutes(2)));
      assertFalse(client.tryAdvanceFence("payout:batch:77", lease1.fenceToken(), Duration.ofMinutes(2)));
      assertEquals(3L, client.currentFence("payout:batch:77"));

      lease3.close();

      AtomicLong fourthFence = new AtomicLong();
      assertTrue(client.runIfAcquiredFenced("job:unknown:race", "pod-final", Duration.ofSeconds(3), fourthFence::set));
      assertEquals(4L, fourthFence.get());
      assertEquals(4L, client.currentLockFenceSequence("job:unknown:race"));
      assertEquals(4L, client.currentFence("job:unknown:race"));
      assertTrue(client.isFenceCurrent("job:unknown:race", 4L));
      assertFalse(client.isFenceCurrent("job:unknown:race", 3L));

      // Verify persistent fence sequence key carries a positive 24h sliding TTL on real Redis 7 (no memory leak)
      Long seqTtlSeconds = template.getExpire(prefix + "fence:{" + prefix + "job:unknown:race}");
      assertTrue(seqTtlSeconds != null && seqTtlSeconds > 3600L,
          "Fence sequence key must carry positive sliding TTL (>1h), actual=" + seqTtlSeconds);
    } finally {
      cf.destroy();
    }
  }

  @Test
  void redisIdempotencyGuardEnforcesAtomic16ThreadAcquireFencingReplayAndConflictOnRealRedis7() throws Exception {
    LettuceConnectionFactory cf = connectRedis();
    try {
      StringRedisTemplate template = new StringRedisTemplate(cf);
      template.afterPropertiesSet();
      String prefix = "alop:it:idem:" + UUID.randomUUID().toString().substring(0, 8) + ":";
      RedisIdempotencyGuard guard = new RedisIdempotencyGuard(template, prefix);
      IdempotencyKey key = new IdempotencyKey(100L, "order.submit", "idem-race-1");
      Instant now = Instant.now();

      int threads = 16;
      ExecutorService pool = Executors.newFixedThreadPool(threads);
      CountDownLatch ready = new CountDownLatch(threads);
      CountDownLatch go = new CountDownLatch(1);
      AtomicInteger acquired = new AtomicInteger();
      AtomicInteger inProgress = new AtomicInteger();
      AtomicReference<String> winnerToken = new AtomicReference<>();

      List<Future<?>> futures = new ArrayList<>();
      for (int i = 0; i < threads; i++) {
        futures.add(pool.submit(() -> {
          ready.countDown();
          try {
            go.await();
            IdempotencyGuard.CheckResult res = guard.tryAcquire(key, "sha256-same", now, Duration.ofMinutes(2));
            if (res.acquired()) {
              acquired.incrementAndGet();
              winnerToken.set(res.record().executionToken());
            } else if (res.isInProgress()) {
              inProgress.incrementAndGet();
            }
          } catch (Exception ignored) {
          }
        }));
      }
      ready.await();
      go.countDown();
      for (Future<?> f : futures) {
        f.get();
      }
      pool.shutdown();

      assertEquals(1, acquired.get(), "Strictly 1 of 16 concurrent callers may acquire PROCESSING state");
      assertEquals(threads - 1, inProgress.get(), "All other concurrent same-hash callers must see IN_PROGRESS");

      // Different payload hash while PROCESSING -> CONFLICT
      assertTrue(guard.tryAcquire(key, "sha256-tampered", now.plusSeconds(1), Duration.ofMinutes(2)).isConflict());
      // Wrong executionToken cannot complete
      assertTrue(guard.complete(key, "stale-token", "BAD", now.plusSeconds(1)).isEmpty());
      // Matching executionToken completes atomically
      Optional<IdempotencyRecord> done = guard.complete(key, winnerToken.get(), "ORDER-999", now.plusSeconds(2));
      assertTrue(done.isPresent());
      assertEquals(IdempotencyRecord.Status.COMPLETED, done.get().status());

      // Replay returns exact stored reference
      IdempotencyGuard.CheckResult replay = guard.tryAcquire(key, "sha256-same", now.plusSeconds(3), Duration.ofMinutes(2));
      assertTrue(replay.isReplay());
      assertEquals("ORDER-999", replay.record().resultReference());
      assertEquals("ORDER-999", guard.find(key).orElseThrow().resultReference());

      // Failed execution re-acquisition + stale-token fencing
      IdempotencyKey retryKey = new IdempotencyKey(100L, "order.submit", "idem-fail-retry");
      String tok1 = guard.tryAcquire(retryKey, "sha256-r", now, Duration.ofMinutes(2)).record().executionToken();
      assertTrue(guard.fail(retryKey, tok1, "TRANSIENT_ERR", now.plusSeconds(1)).isPresent());
      IdempotencyGuard.CheckResult retryAcq = guard.tryAcquire(retryKey, "sha256-r", now.plusSeconds(2), Duration.ofMinutes(2));
      assertTrue(retryAcq.acquired());
      assertTrue(guard.complete(retryKey, tok1, "STALE_RESULT", now.plusSeconds(3)).isEmpty());
      assertTrue(guard.complete(retryKey, retryAcq.record().executionToken(), "FINAL_OK", now.plusSeconds(3)).isPresent());
    } finally {
      cf.destroy();
    }
  }
}
