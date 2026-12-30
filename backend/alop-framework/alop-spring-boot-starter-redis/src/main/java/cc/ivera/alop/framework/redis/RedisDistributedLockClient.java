package cc.ivera.alop.framework.redis;

import cc.ivera.alop.framework.lock.DistributedLockClient;
import cc.ivera.alop.framework.lock.LockLease;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/**
 * Multi-replica {@link DistributedLockClient} backed by atomic Redis {@code SET NX PX}
 * acquisition and atomic Lua owner-token compare-and-delete release / compare-and-pexpire renewal.
 */
public final class RedisDistributedLockClient implements DistributedLockClient {

  private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
      "if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('DEL', KEYS[1]) else return 0 end",
      Long.class);

  private static final DefaultRedisScript<Long> RENEW_SCRIPT = new DefaultRedisScript<>(
      "if redis.call('GET', KEYS[1]) == ARGV[1] then return redis.call('PEXPIRE', KEYS[1], ARGV[2]) else return 0 end",
      Long.class);

  private final StringRedisTemplate redisTemplate;
  private final String keyPrefix;
  private final Clock clock;

  public RedisDistributedLockClient(StringRedisTemplate redisTemplate) {
    this(redisTemplate, "alop:lock:", Clock.systemUTC());
  }

  public RedisDistributedLockClient(StringRedisTemplate redisTemplate, String keyPrefix) {
    this(redisTemplate, keyPrefix, Clock.systemUTC());
  }

  public RedisDistributedLockClient(StringRedisTemplate redisTemplate, String keyPrefix, Clock clock) {
    this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
    this.keyPrefix = (keyPrefix == null || keyPrefix.isBlank()) ? "alop:lock:" : keyPrefix.trim();
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  @Override
  public Optional<LockLease> tryAcquire(String key, String ownerToken, Duration leaseDuration) {
    String cleanKey = requireNonBlank(key, "key");
    String cleanOwner = requireNonBlank(ownerToken, "ownerToken");
    if (leaseDuration == null || leaseDuration.isZero() || leaseDuration.isNegative()) {
      throw new IllegalArgumentException("leaseDuration must be positive");
    }
    Duration effectiveTtl = Duration.ofMillis(Math.max(1L, leaseDuration.toMillis()));
    Boolean acquired = redisTemplate.opsForValue().setIfAbsent(keyPrefix + cleanKey, cleanOwner, effectiveTtl);
    if (!Boolean.TRUE.equals(acquired)) {
      return Optional.empty();
    }
    return Optional.of(new LockLease(
        cleanKey,
        cleanOwner,
        clock.instant().plus(effectiveTtl),
        () -> release(cleanKey, cleanOwner)));
  }

  @Override
  public boolean release(String key, String ownerToken) {
    String cleanKey = requireNonBlank(key, "key");
    String cleanOwner = requireNonBlank(ownerToken, "ownerToken");
    Long removed = redisTemplate.execute(RELEASE_SCRIPT, List.of(keyPrefix + cleanKey), cleanOwner);
    return Long.valueOf(1L).equals(removed);
  }

  /**
   * Atomically extends the lock TTL only if {@code ownerToken} still holds the lock.
   */
  public boolean renew(String key, String ownerToken, Duration leaseDuration) {
    String cleanKey = requireNonBlank(key, "key");
    String cleanOwner = requireNonBlank(ownerToken, "ownerToken");
    if (leaseDuration == null || leaseDuration.isZero() || leaseDuration.isNegative()) {
      throw new IllegalArgumentException("leaseDuration must be positive");
    }
    long ttlMs = Math.max(1L, leaseDuration.toMillis());
    Long renewed = redisTemplate.execute(
        RENEW_SCRIPT, List.of(keyPrefix + cleanKey), cleanOwner, Long.toString(ttlMs));
    return Long.valueOf(1L).equals(renewed);
  }

  private static String requireNonBlank(String value, String field) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(field + " must not be blank");
    }
    return value.trim();
  }
}
