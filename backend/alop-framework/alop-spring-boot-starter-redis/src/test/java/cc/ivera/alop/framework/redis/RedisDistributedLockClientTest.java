package cc.ivera.alop.framework.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.lock.LockLease;
import java.lang.reflect.Proxy;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.ValueOperations;
import org.springframework.data.redis.core.script.RedisScript;

class RedisDistributedLockClientTest {

  @Test
  void acquiresReleasesRenewsWithOwnerTokenFencingAndRunIfAcquired() {
    Map<String, String> values = new HashMap<>();
    Map<String, Long> ttls = new HashMap<>();

    @SuppressWarnings("unchecked")
    ValueOperations<String, String> ops = (ValueOperations<String, String>) Proxy.newProxyInstance(
        RedisDistributedLockClientTest.class.getClassLoader(),
        new Class<?>[] {ValueOperations.class},
        (proxy, method, args) -> {
          if ("setIfAbsent".equals(method.getName()) && args != null && args.length == 3) {
            String k = (String) args[0];
            String v = (String) args[1];
            Duration d = (Duration) args[2];
            if (values.containsKey(k)) {
              return Boolean.FALSE;
            }
            values.put(k, v);
            ttls.put(k, d.toMillis());
            return Boolean.TRUE;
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
        String k = keys.get(0);
        String owner = String.valueOf(args[0]);
        String body = script.getScriptAsString();
        if (body.contains("DEL")) {
          if (owner.equals(values.get(k))) {
            values.remove(k);
            ttls.remove(k);
            return (T) Long.valueOf(1L);
          }
          return (T) Long.valueOf(0L);
        }
        if (body.contains("PEXPIRE")) {
          if (owner.equals(values.get(k))) {
            ttls.put(k, Long.parseLong(String.valueOf(args[1])));
            return (T) Long.valueOf(1L);
          }
          return (T) Long.valueOf(0L);
        }
        return null;
      }
    };

    Clock fixed = Clock.fixed(Instant.parse("2026-12-30T07:00:00Z"), ZoneOffset.UTC);
    RedisDistributedLockClient client = new RedisDistributedLockClient(template, "alop:lock:", fixed);

    Optional<LockLease> lease1 = client.tryAcquire("job:unknown:ap", "pod-0", Duration.ofSeconds(30));
    assertTrue(lease1.isPresent());
    assertTrue(client.tryAcquire("job:unknown:ap", "pod-1", Duration.ofSeconds(30)).isEmpty());

    // Wrong owner cannot release or renew
    assertFalse(client.release("job:unknown:ap", "pod-1"));
    assertFalse(client.renew("job:unknown:ap", "pod-1", Duration.ofSeconds(60)));
    assertTrue(client.renew("job:unknown:ap", "pod-0", Duration.ofSeconds(60)));
    assertEquals(60_000L, ttls.get("alop:lock:job:unknown:ap"));

    // Auto-close releases atomically and allows next pod
    lease1.get().close();
    assertTrue(lease1.get().isReleased());

    AtomicInteger runs = new AtomicInteger();
    assertTrue(client.runIfAcquired("job:unknown:ap", "pod-1", Duration.ofSeconds(10), () -> {
      runs.incrementAndGet();
      assertFalse(client.runIfAcquired("job:unknown:ap", "pod-2", Duration.ofSeconds(10), runs::incrementAndGet));
    }));
    assertEquals(1, runs.get());
    assertFalse(values.containsKey("alop:lock:job:unknown:ap"));
  }
}
