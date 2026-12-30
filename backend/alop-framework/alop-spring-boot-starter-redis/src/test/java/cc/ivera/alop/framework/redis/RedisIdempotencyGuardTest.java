package cc.ivera.alop.framework.redis;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import cc.ivera.alop.framework.idempotency.IdempotencyGuard;
import cc.ivera.alop.framework.idempotency.IdempotencyKey;
import cc.ivera.alop.framework.idempotency.IdempotencyRecord;
import java.lang.reflect.Proxy;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;

class RedisIdempotencyGuardTest {

  @Test
  void enforcesAtomicAcquireInProgressReplayConflictAndExecutionTokenFencing() {
    Map<String, Map<String, String>> hashes = new HashMap<>();

    @SuppressWarnings("unchecked")
    HashOperations<String, Object, Object> hashOps = (HashOperations<String, Object, Object>) Proxy.newProxyInstance(
        RedisIdempotencyGuardTest.class.getClassLoader(),
        new Class<?>[] {HashOperations.class},
        (proxy, method, args) -> {
          if ("multiGet".equals(method.getName()) && args != null && args.length == 2) {
            Map<String, String> h = hashes.get(String.valueOf(args[0]));
            List<Object> out = new ArrayList<>();
            for (Object f : (Iterable<?>) args[1]) {
              out.add(h == null ? null : h.get(String.valueOf(f)));
            }
            return out;
          }
          return null;
        });

    StringRedisTemplate template = new StringRedisTemplate() {
      @Override
      public HashOperations<String, Object, Object> opsForHash() {
        return hashOps;
      }

      @Override
      @SuppressWarnings("unchecked")
      public <T> T execute(RedisScript<T> script, List<String> keys, Object... args) {
        String k = keys.get(0);
        String body = script.getScriptAsString();
        Map<String, String> cur = hashes.get(k);
        if (body.contains("ACQUIRED")) {
          String reqHash = String.valueOf(args[0]);
          String nowMs = String.valueOf(args[1]);
          String expMs = String.valueOf(args[2]);
          String tok = String.valueOf(args[3]);
          if (cur == null
              || Long.parseLong(cur.get("expiresAtMs")) <= Long.parseLong(nowMs)
              || "FAILED".equals(cur.get("status"))) {
            Map<String, String> created = new HashMap<>();
            created.put("payloadHash", reqHash);
            created.put("status", "PROCESSING");
            created.put("resultReference", "");
            created.put("createdAtMs", nowMs);
            created.put("expiresAtMs", expMs);
            created.put("executionToken", tok);
            hashes.put(k, created);
            return (T) List.of("ACQUIRED", reqHash, "PROCESSING", "", nowMs, expMs, tok);
          }
          String decision;
          if (!reqHash.equals(cur.get("payloadHash"))) {
            decision = "CONFLICT";
          } else if ("PROCESSING".equals(cur.get("status"))) {
            decision = "IN_PROGRESS";
          } else {
            decision = "REPLAY";
          }
          return (T) List.of(
              decision, cur.get("payloadHash"), cur.get("status"), cur.get("resultReference"),
              cur.get("createdAtMs"), cur.get("expiresAtMs"), cur.get("executionToken"));
        }
        // TRANSITION_SCRIPT
        String expectedTok = String.valueOf(args[0]);
        String targetStatus = String.valueOf(args[1]);
        String ref = String.valueOf(args[2]);
        long nowMs = Long.parseLong(String.valueOf(args[3]));
        if (cur == null) {
          return (T) List.of();
        }
        if (Long.parseLong(cur.get("expiresAtMs")) <= nowMs) {
          hashes.remove(k);
          return (T) List.of();
        }
        if (!expectedTok.isEmpty() && !expectedTok.equals(cur.get("executionToken"))) {
          return (T) List.of();
        }
        cur.put("status", targetStatus);
        cur.put("resultReference", ref);
        return (T) List.of(
            cur.get("payloadHash"), targetStatus, ref,
            cur.get("createdAtMs"), cur.get("expiresAtMs"), cur.get("executionToken"));
      }
    };

    RedisIdempotencyGuard guard = new RedisIdempotencyGuard(template, "alop:idempotency:");
    IdempotencyKey key = new IdempotencyKey(100L, "payment.create", "req-001");
    Instant t0 = Instant.parse("2026-12-30T07:00:00Z");

    IdempotencyGuard.CheckResult first = guard.tryAcquire(key, "sha256-a", t0, Duration.ofMinutes(5));
    assertTrue(first.acquired());
    String tok1 = first.record().executionToken();

    // Concurrent same payload -> IN_PROGRESS; different payload -> CONFLICT
    assertTrue(guard.tryAcquire(key, "sha256-a", t0.plusSeconds(1), Duration.ofMinutes(5)).isInProgress());
    assertTrue(guard.tryAcquire(key, "sha256-other", t0.plusSeconds(1), Duration.ofMinutes(5)).isConflict());

    // Wrong token fenced out; matching token completes
    assertTrue(guard.complete(key, "wrong-token", "PAY-1", t0.plusSeconds(2)).isEmpty());
    Optional<IdempotencyRecord> completed = guard.complete(key, tok1, "PAY-1", t0.plusSeconds(2));
    assertTrue(completed.isPresent());
    assertEquals(IdempotencyRecord.Status.COMPLETED, completed.get().status());
    assertEquals("PAY-1", completed.get().resultReference());

    // Subsequent identical request -> REPLAY with stored reference
    IdempotencyGuard.CheckResult replay = guard.tryAcquire(key, "sha256-a", t0.plusSeconds(3), Duration.ofMinutes(5));
    assertTrue(replay.isReplay());
    assertEquals("PAY-1", replay.record().resultReference());
    assertEquals("PAY-1", guard.find(key).orElseThrow().resultReference());

    // Failed execution can be re-acquired and fences out stale failure token
    IdempotencyKey key2 = new IdempotencyKey(100L, "payment.create", "req-002");
    IdempotencyGuard.CheckResult acq1 = guard.tryAcquire(key2, "sha256-b", t0, Duration.ofMinutes(5));
    assertTrue(guard.fail(key2, acq1.record().executionToken(), "ERR_TIMEOUT", t0.plusSeconds(1)).isPresent());
    IdempotencyGuard.CheckResult acq2 = guard.tryAcquire(key2, "sha256-b", t0.plusSeconds(2), Duration.ofMinutes(5));
    assertTrue(acq2.acquired());
    assertTrue(guard.complete(key2, acq1.record().executionToken(), "STALE", t0.plusSeconds(3)).isEmpty());
    assertTrue(guard.complete(key2, acq2.record().executionToken(), "FRESH", t0.plusSeconds(3)).isPresent());
  }
}
