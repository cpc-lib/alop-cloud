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
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Real Redis 7 Docker integration tests verifying atomic Lua concurrency semantics for
 * {@link RedisDistributedLockClient} and {@link RedisIdempotencyGuard}.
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
  void redisDistributedLockEnforcesSingleWinnerOwnerFencingRenewAndExpiryTakeover() throws Exception {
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
        final String owner = "pod-" + i;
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
      LockLease lease = winnerLease.get();
      // Wrong owner cannot release or renew
      assertFalse(client.release("job:unknown:race", "intruder-pod"));
      assertFalse(client.renew("job:unknown:race", "intruder-pod", Duration.ofSeconds(10)));
      // Owner can renew and release
      assertTrue(client.renew("job:unknown:race", lease.ownerToken(), Duration.ofSeconds(10)));
      lease.close();
      // After close, another pod acquires cleanly
      Optional<LockLease> next = client.tryAcquire("job:unknown:race", "pod-next", Duration.ofMillis(200));
      assertTrue(next.isPresent());
      // After TTL expiry without explicit release, a new pod takes over cleanly
      Thread.sleep(280L);
      Optional<LockLease> takenOver = client.tryAcquire("job:unknown:race", "pod-takeover", Duration.ofSeconds(5));
      assertTrue(takenOver.isPresent());
      // Expired previous owner's late release must NOT delete pod-takeover's lock
      assertFalse(client.release("job:unknown:race", "pod-next"));
      assertTrue(client.tryAcquire("job:unknown:race", "pod-blocked", Duration.ofSeconds(5)).isEmpty());
      takenOver.get().close();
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
