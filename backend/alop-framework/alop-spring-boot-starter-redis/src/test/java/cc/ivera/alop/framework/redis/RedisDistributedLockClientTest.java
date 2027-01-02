package cc.ivera.alop.framework.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.lock.LockLease;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

class RedisDistributedLockClientTest {

  @Test
  void acquiresReleasesRenewsWithMonotonicFenceTokenSlidingTtlMetricsAndZombieWriteProtection() {
    Map<String, String> values = new HashMap<>();
    Map<String, Long> ttls = new HashMap<>();

    @SuppressWarnings("unchecked")
    ValueOperations<String, String> ops = (ValueOperations<String, String>) Proxy.newProxyInstance(
        RedisDistributedLockClientTest.class.getClassLoader(),
        new Class<?>[] {ValueOperations.class},
        (proxy, method, args) -> {
          if ("get".equals(method.getName()) && args != null && args.length == 1) {
            return values.get(String.valueOf(args[0]));
          }
          return null;
        });

    StringRedisTemplate template = new StringRedisTemplate() {
      @Override
      public ValueOperations<String, String> opsForValue() {
        return ops;
      }

      @Override
      @SuppressWarnings("unchecked")
      public <T> T execute(RedisScript<T> script, List<String> keys, Object... args) {
        String body = script.getScriptAsString();
        if (body.contains("INCR")) {
          String lockKey = keys.get(0);
          String fenceKey = keys.get(1);
          if (values.containsKey(lockKey)) {
            return (T) Long.valueOf(0L);
          }
          long nextFence = Long.parseLong(values.getOrDefault(fenceKey, "0")) + 1L;
          values.put(fenceKey, Long.toString(nextFence));
          ttls.put(fenceKey, Long.parseLong(String.valueOf(args[2])));
          values.put(lockKey, nextFence + ":" + args[0]);
          ttls.put(lockKey, Long.parseLong(String.valueOf(args[1])));
          return (T) Long.valueOf(nextFence);
        } else if (body.contains("DEL")) {
          String lockKey = keys.get(0);
          String cur = values.get(lockKey);
          if (cur == null) {
            return (T) Long.valueOf(0L);
          }
          int sep = cur.indexOf(':');
          String curFence = sep >= 0 ? cur.substring(0, sep) : "";
          String curOwner = sep >= 0 ? cur.substring(sep + 1) : cur;
          String expectedOwner = String.valueOf(args[0]);
          String expectedFence = String.valueOf(args[1]);
          if (!curOwner.equals(expectedOwner)) {
            return (T) Long.valueOf(0L);
          }
          if (!expectedFence.isEmpty() && !curFence.equals(expectedFence)) {
            return (T) Long.valueOf(-1L);
          }
          values.remove(lockKey);
          ttls.remove(lockKey);
          return (T) Long.valueOf(1L);
        } else if (body.contains("incoming > cur")) {
          String resourceFenceKey = keys.get(0);
          long cur = Long.parseLong(values.getOrDefault(resourceFenceKey, "0"));
          long incoming = Long.parseLong(String.valueOf(args[0]));
          long ttlMs = Long.parseLong(String.valueOf(args[1]));
          if (incoming > cur) {
            values.put(resourceFenceKey, Long.toString(incoming));
            if (ttlMs > 0L) {
              ttls.put(resourceFenceKey, ttlMs);
            }
            return (T) Long.valueOf(1L);
          }
          return (T) Long.valueOf(0L);
        } else if (body.contains("PEXPIRE")) {
          String lockKey = keys.get(0);
          String cur = values.get(lockKey);
          if (cur == null) {
            return (T) Long.valueOf(0L);
          }
          int sep = cur.indexOf(':');
          String curFence = sep >= 0 ? cur.substring(0, sep) : "";
          String curOwner = sep >= 0 ? cur.substring(sep + 1) : cur;
          String expectedOwner = String.valueOf(args[0]);
          long newTtl = Long.parseLong(String.valueOf(args[1]));
          String expectedFence = String.valueOf(args[2]);
          if (!curOwner.equals(expectedOwner)) {
            return (T) Long.valueOf(0L);
          }
          if (!expectedFence.isEmpty() && !curFence.equals(expectedFence)) {
            return (T) Long.valueOf(-1L);
          }
          ttls.put(lockKey, newTtl);
          return (T) Long.valueOf(1L);
        }
        return null;
      }
    };

    Clock fixed = Clock.fixed(Instant.parse("2026-12-30T07:00:00Z"), ZoneOffset.UTC);
    SimpleMeterRegistry meters = new SimpleMeterRegistry();
    RedisDistributedLockClient client = new RedisDistributedLockClient(template, "alop:lock:", fixed, meters);

    // Owner token containing colons (e.g. pod IP:port) parses cleanly and sets 24h sequence TTL
    Optional<LockLease> lease1 = client.tryAcquire("job:unknown:ap", "10.244.0.8:8080-pod-0", Duration.ofSeconds(30));
    assertTrue(lease1.isPresent());
    assertEquals(1L, lease1.get().fenceToken());
    assertEquals(1L, client.currentLockFenceSequence("job:unknown:ap"));
    assertEquals(
        Duration.ofHours(24).toMillis(),
        ttls.get(client.fenceSequenceKey("job:unknown:ap")),
        "Fence sequence key must carry a 24h sliding retention TTL so ephemeral keys never leak memory");
    assertTrue(client.tryAcquire("job:unknown:ap", "pod-1", Duration.ofSeconds(30)).isEmpty());

    // Wrong owner cannot release or renew
    assertFalse(client.release("job:unknown:ap", "pod-1"));
    assertFalse(client.renew("job:unknown:ap", "pod-1", Duration.ofSeconds(60)));
    assertTrue(client.renew(lease1.get(), Duration.ofSeconds(60)));
    assertEquals(60_000L, ttls.get("alop:lock:job:unknown:ap"));

    // Simulate TTL expiry of lease1 (fence=1), followed by SAME owner re-acquiring lease2 (fence=2)
    values.remove("alop:lock:job:unknown:ap");
    ttls.remove("alop:lock:job:unknown:ap");

    LockLease lease2 = client.tryAcquire("job:unknown:ap", "10.244.0.8:8080-pod-0", Duration.ofSeconds(30)).orElseThrow();
    assertEquals(2L, lease2.fenceToken());
    assertTrue(lease2.supersedes(lease1.get().fenceToken()));

    // Stale lease1 (same ownerToken, stale fence=1) MUST NOT renew or release lease2!
    assertFalse(client.renew(lease1.get(), Duration.ofSeconds(90)));
    assertFalse(client.release("job:unknown:ap", "10.244.0.8:8080-pod-0", 1L));
    lease1.get().close();
    assertTrue(values.containsKey("alop:lock:job:unknown:ap"));

    // Downstream resource high-water-mark fencing rejects stale fence=1 after fence=2 commits
    assertTrue(client.tryAdvanceFence("ap:payout:req-99", lease2.fenceToken(), Duration.ofMinutes(10)));
    assertEquals(2L, client.currentFence("ap:payout:req-99"));
    assertTrue(client.isFenceCurrent("ap:payout:req-99", 2L));
    assertFalse(client.isFenceCurrent("ap:payout:req-99", 1L));
    assertFalse(client.tryAdvanceFence("ap:payout:req-99", lease1.get().fenceToken(), Duration.ofMinutes(10)));
    assertEquals(2L, client.currentFence("ap:payout:req-99"));

    // Active lease2 closes cleanly and next acquisition via runIfAcquiredFenced gets fence=3
    lease2.close();
    assertFalse(values.containsKey("alop:lock:job:unknown:ap"));

    AtomicInteger runs = new AtomicInteger();
    AtomicLong fencedToken = new AtomicLong();
    assertTrue(client.runIfAcquiredFenced("job:unknown:ap", "pod-1", Duration.ofSeconds(10), fence -> {
      runs.incrementAndGet();
      fencedToken.set(fence);
      assertTrue(client.isFenceCurrent("job:unknown:ap", fence));
      assertFalse(client.runIfAcquired("job:unknown:ap", "pod-2", Duration.ofSeconds(10), runs::incrementAndGet));
    }));
    assertEquals(1, runs.get());
    assertEquals(3L, fencedToken.get());
    assertEquals(3L, client.currentFence("job:unknown:ap"));
    assertEquals(3L, client.currentLockFenceSequence("job:unknown:ap"));
    assertFalse(values.containsKey("alop:lock:job:unknown:ap"));

    // Verify Micrometer Prometheus metrics for acquisitions, contentions, and fence rejections
    assertEquals(3.0, meters.counter(RedisDistributedLockClient.METRIC_LOCK_ACQUISITIONS, "outcome", "acquired").count());
    assertEquals(2.0, meters.counter(RedisDistributedLockClient.METRIC_LOCK_ACQUISITIONS, "outcome", "contended").count());
    assertEquals(1.0, meters.counter(RedisDistributedLockClient.METRIC_FENCE_REJECTIONS, "operation", "renew").count());
    assertEquals(2.0, meters.counter(RedisDistributedLockClient.METRIC_FENCE_REJECTIONS, "operation", "release").count());
    assertEquals(1.0, meters.counter(RedisDistributedLockClient.METRIC_FENCE_REJECTIONS, "operation", "advance").count());
  }

  @Test
  void lockKeyAndFenceSequenceKeyAlwaysMapToIdenticalRedisClusterCrc16Slot() {
    RedisDistributedLockClient client = new RedisDistributedLockClient(new StringRedisTemplate());
    List<String> sampleKeys = List.of(
        "job:unknown-query:payment-order-refund",
        "job:unknown-query:payment-withdraw",
        "job:unknown-query:ap-payout",
        "job:unknown-query:invoice",
        "job:unknown-query:agreement-sales",
        "job:periodic:billing-generate",
        "alop:t:100:room:9001",
        "{tenant:100}:payout:batch:88",
        "order:{991827}:lock");

    for (String key : sampleKeys) {
      String lk = client.lockKey(key);
      String fk = client.fenceSequenceKey(key);
      assertEquals(
          redisClusterHashSlot(lk),
          redisClusterHashSlot(fk),
          "KEYS[1] (" + lk + ") and KEYS[2] (" + fk + ") must share the exact same Redis Cluster CRC16 slot");
    }
  }

  /** Reference Redis Cluster CRC16-CCITT (XMODEM, poly 0x1021) hash slot implementation (0..16383). */
  private static int redisClusterHashSlot(String key) {
    int s = key.indexOf('{');
    String effective = key;
    if (s >= 0) {
      int e = key.indexOf('}', s + 1);
      if (e > s + 1) {
        effective = key.substring(s + 1, e);
      }
    }
    byte[] bytes = effective.getBytes(StandardCharsets.UTF_8);
    int crc = 0;
    for (byte b : bytes) {
      crc ^= (b & 0xFF) << 8;
      for (int i = 0; i < 8; i++) {
        if ((crc & 0x8000) != 0) {
          crc = ((crc << 1) ^ 0x1021) & 0xFFFF;
        } else {
          crc = (crc << 1) & 0xFFFF;
        }
      }
    }
    return crc & 0x3FFF;
  }
}
