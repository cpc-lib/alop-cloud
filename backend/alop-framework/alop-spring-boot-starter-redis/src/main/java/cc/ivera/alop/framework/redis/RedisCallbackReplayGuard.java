package cc.ivera.alop.framework.redis;

import cc.ivera.alop.framework.security.CallbackReplayGuard;
import java.time.Duration;
import java.util.Objects;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Distributed multi-replica {@link CallbackReplayGuard} backed by atomic Redis {@code SET NX EX}.
 * Throws {@link CallbackReplayStoreException} if Redis returns {@code null} or errors out.
 */
public final class RedisCallbackReplayGuard implements CallbackReplayGuard {

  private final StringRedisTemplate redisTemplate;
  private final String keyPrefix;

  public RedisCallbackReplayGuard(StringRedisTemplate redisTemplate, String keyPrefix) {
    this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
    if (keyPrefix == null || keyPrefix.isBlank()) {
      throw new IllegalArgumentException("keyPrefix must not be blank");
    }
    this.keyPrefix = keyPrefix;
  }

  @Override
  public boolean tryAcquire(String key, Duration ttl) {
    if (key == null || key.isBlank() || ttl == null || ttl.isZero() || ttl.isNegative()) {
      throw new IllegalArgumentException("key and positive ttl are required");
    }
    try {
      Boolean acquired = redisTemplate.opsForValue().setIfAbsent(keyPrefix + key, "1", ttl);
      if (acquired == null) {
        throw new CallbackReplayStoreException("Redis SET NX EX returned null for callback replay key");
      }
      return acquired;
    } catch (CallbackReplayStoreException ex) {
      throw ex;
    } catch (RuntimeException ex) {
      throw new CallbackReplayStoreException("Redis callback replay store unavailable", ex);
    }
  }

  @Override
  public void release(String key) {
    if (key == null || key.isBlank()) {
      return;
    }
    try {
      redisTemplate.delete(keyPrefix + key);
    } catch (RuntimeException ignored) {
      // Best-effort release on retryable 5xx
    }
  }
}
