package cc.ivera.alop.framework.security;

import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Bounded process-local {@link CallbackReplayGuard} fallback for single-node dev and tests.
 * Multi-replica production deployments should use {@code RedisCallbackReplayGuard} ({@code SET NX EX}).
 */
public final class InMemoryCallbackReplayGuard implements CallbackReplayGuard {

  private final int maxEntries;
  private final Clock clock;
  private final ConcurrentHashMap<String, Long> seen = new ConcurrentHashMap<>();

  public InMemoryCallbackReplayGuard() {
    this(10_000, Clock.systemUTC());
  }

  public InMemoryCallbackReplayGuard(int maxEntries, Clock clock) {
    this.maxEntries = Math.max(1, maxEntries);
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public boolean tryAcquire(String key, Duration ttl) {
    if (key == null || key.isBlank() || ttl == null || ttl.isZero() || ttl.isNegative()) {
      throw new IllegalArgumentException("key and positive ttl are required");
    }
    long nowMs = clock.instant().toEpochMilli();
    if (seen.size() >= maxEntries) {
      seen.entrySet().removeIf(e -> e.getValue() < nowMs);
      if (seen.size() >= maxEntries) {
        int drop = Math.max(1, maxEntries / 10);
        var it = seen.entrySet().iterator();
        while (it.hasNext() && drop > 0) {
          var e = it.next();
          if (seen.remove(e.getKey(), e.getValue())) {
            drop--;
          }
        }
      }
    }
    long expiresAtMs = nowMs + ttl.toMillis();
    Long existing = seen.putIfAbsent(key, expiresAtMs);
    if (existing == null) {
      return true;
    }
    if (existing < nowMs) {
      return seen.replace(key, existing, expiresAtMs);
    }
    return false;
  }

  @Override
  public void release(String key) {
    if (key != null && !key.isBlank()) {
      seen.remove(key);
    }
  }
}
