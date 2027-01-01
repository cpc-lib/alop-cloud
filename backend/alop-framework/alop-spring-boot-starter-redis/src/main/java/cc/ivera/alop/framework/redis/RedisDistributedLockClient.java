package cc.ivera.alop.framework.redis;

import cc.ivera.alop.framework.lock.DistributedLockClient;
import cc.ivera.alop.framework.lock.FencingTokenTracker;
import cc.ivera.alop.framework.lock.LockLease;
import java.time.Clock;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/**
 * Multi-replica {@link DistributedLockClient} and {@link FencingTokenTracker} backed by atomic
 * single-round-trip Redis Lua scripts, compatible with Redis Standalone, Sentinel, and Cluster.
 *
 * <p>Lock acquisition atomically checks {@code EXISTS KEYS[1] == 0}, increments a persistent
 * per-lock monotonic sequence {@code INCR KEYS[2]} (with a 24h+ sliding retention TTL so ephemeral
 * lock keys never leak memory), and stores {@code "<fenceToken>:<ownerToken>"} with {@code PX}
 * millisecond TTL.
 *
 * <p><b>Redis Cluster slot safety:</b> when {@code lockKey} does not already carry a {@code {tag}}
 * hash tag, {@code fenceSequenceKey} embeds {@code "{" + lockKey + "}"} so Redis Cluster hashes
 * the exact {@code lockKey} bytes for both {@code KEYS[1]} and {@code KEYS[2]}, guaranteeing
 * identical CRC16 hash slots without {@code CROSSSLOT} errors while keeping {@code KEYS[1]} in
 * its canonical {@code <prefix><key>} format.
 */
public final class RedisDistributedLockClient implements DistributedLockClient, FencingTokenTracker {

  private static final long MIN_SEQUENCE_RETENTION_MS = Duration.ofHours(24).toMillis();

  private static final DefaultRedisScript<Long> ACQUIRE_SCRIPT = new DefaultRedisScript<>(
      "if redis.call('EXISTS', KEYS[1]) == 0 then "
          + "local fence = redis.call('INCR', KEYS[2]); "
          + "redis.call('PEXPIRE', KEYS[2], ARGV[3]); "
          + "redis.call('SET', KEYS[1], tostring(fence) .. ':' .. ARGV[1], 'PX', ARGV[2]); "
          + "return fence "
          + "end; "
          + "return 0",
      Long.class);

  private static final DefaultRedisScript<Long> RELEASE_SCRIPT = new DefaultRedisScript<>(
      "local cur = redis.call('GET', KEYS[1]); "
          + "if not cur then return 0 end; "
          + "local sep = string.find(cur, ':', 1, true); "
          + "local curFence = ''; "
          + "local curOwner = cur; "
          + "if sep then "
          + "curFence = string.sub(cur, 1, sep - 1); "
          + "curOwner = string.sub(cur, sep + 1); "
          + "end; "
          + "if curOwner ~= ARGV[1] then return 0 end; "
          + "if ARGV[2] ~= '' and curFence ~= ARGV[2] then return 0 end; "
          + "return redis.call('DEL', KEYS[1])",
      Long.class);

  private static final DefaultRedisScript<Long> RENEW_SCRIPT = new DefaultRedisScript<>(
      "local cur = redis.call('GET', KEYS[1]); "
          + "if not cur then return 0 end; "
          + "local sep = string.find(cur, ':', 1, true); "
          + "local curFence = ''; "
          + "local curOwner = cur; "
          + "if sep then "
          + "curFence = string.sub(cur, 1, sep - 1); "
          + "curOwner = string.sub(cur, sep + 1); "
          + "end; "
          + "if curOwner ~= ARGV[1] then return 0 end; "
          + "if ARGV[3] ~= '' and curFence ~= ARGV[3] then return 0 end; "
          + "return redis.call('PEXPIRE', KEYS[1], ARGV[2])",
      Long.class);

  private static final DefaultRedisScript<Long> ADVANCE_FENCE_SCRIPT = new DefaultRedisScript<>(
      "local cur = tonumber(redis.call('GET', KEYS[1]) or '0'); "
          + "local incoming = tonumber(ARGV[1]); "
          + "if incoming > cur then "
          + "local ttl = tonumber(ARGV[2]); "
          + "if ttl and ttl > 0 then "
          + "redis.call('SET', KEYS[1], tostring(incoming), 'PX', ARGV[2]); "
          + "else "
          + "redis.call('SET', KEYS[1], tostring(incoming)); "
          + "end; "
          + "return 1; "
          + "end; "
          + "return 0",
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
    requirePositiveDuration(leaseDuration, "leaseDuration");

    long ttlMs = Math.max(1L, leaseDuration.toMillis());
    long sequenceRetentionMs = Math.max(ttlMs * 60L, MIN_SEQUENCE_RETENTION_MS);
    Duration effectiveTtl = Duration.ofMillis(ttlMs);
    Long fenceToken = redisTemplate.execute(
        ACQUIRE_SCRIPT,
        List.of(lockKey(cleanKey), fenceSequenceKey(cleanKey)),
        cleanOwner,
        Long.toString(ttlMs),
        Long.toString(sequenceRetentionMs));
    if (fenceToken == null || fenceToken <= 0L) {
      return Optional.empty();
    }
    long issuedFence = fenceToken;
    return Optional.of(new LockLease(
        cleanKey,
        cleanOwner,
        issuedFence,
        clock.instant().plus(effectiveTtl),
        () -> release(cleanKey, cleanOwner, issuedFence)));
  }

  @Override
  public boolean release(String key, String ownerToken) {
    String cleanKey = requireNonBlank(key, "key");
    String cleanOwner = requireNonBlank(ownerToken, "ownerToken");
    Long removed = redisTemplate.execute(
        RELEASE_SCRIPT, List.of(lockKey(cleanKey)), cleanOwner, "");
    return Long.valueOf(1L).equals(removed);
  }

  @Override
  public boolean release(String key, String ownerToken, long fenceToken) {
    String cleanKey = requireNonBlank(key, "key");
    String cleanOwner = requireNonBlank(ownerToken, "ownerToken");
    if (fenceToken <= 0L) {
      throw new IllegalArgumentException("fenceToken must be positive");
    }
    Long removed = redisTemplate.execute(
        RELEASE_SCRIPT, List.of(lockKey(cleanKey)), cleanOwner, Long.toString(fenceToken));
    return Long.valueOf(1L).equals(removed);
  }

  /**
   * Atomically extends the lock TTL only if {@code ownerToken} still holds the lock.
   */
  @Override
  public boolean renew(String key, String ownerToken, Duration leaseDuration) {
    String cleanKey = requireNonBlank(key, "key");
    String cleanOwner = requireNonBlank(ownerToken, "ownerToken");
    requirePositiveDuration(leaseDuration, "leaseDuration");
    long ttlMs = Math.max(1L, leaseDuration.toMillis());
    Long renewed = redisTemplate.execute(
        RENEW_SCRIPT, List.of(lockKey(cleanKey)), cleanOwner, Long.toString(ttlMs), "");
    return Long.valueOf(1L).equals(renewed);
  }

  /**
   * Atomically extends the lock TTL only if both {@code ownerToken} and {@code fenceToken} still
   * match the active lock holder.
   */
  @Override
  public boolean renew(String key, String ownerToken, long fenceToken, Duration leaseDuration) {
    String cleanKey = requireNonBlank(key, "key");
    String cleanOwner = requireNonBlank(ownerToken, "ownerToken");
    if (fenceToken <= 0L) {
      throw new IllegalArgumentException("fenceToken must be positive");
    }
    requirePositiveDuration(leaseDuration, "leaseDuration");
    long ttlMs = Math.max(1L, leaseDuration.toMillis());
    Long renewed = redisTemplate.execute(
        RENEW_SCRIPT,
        List.of(lockKey(cleanKey)),
        cleanOwner,
        Long.toString(ttlMs),
        Long.toString(fenceToken));
    return Long.valueOf(1L).equals(renewed);
  }

  @Override
  public boolean tryAdvanceFence(String resourceKey, long fenceToken) {
    String cleanResource = requireNonBlank(resourceKey, "resourceKey");
    if (fenceToken <= 0L) {
      throw new IllegalArgumentException("fenceToken must be positive");
    }
    Long advanced = redisTemplate.execute(
        ADVANCE_FENCE_SCRIPT,
        List.of(resourceFenceKey(cleanResource)),
        Long.toString(fenceToken),
        "0");
    return Long.valueOf(1L).equals(advanced);
  }

  @Override
  public boolean tryAdvanceFence(String resourceKey, long fenceToken, Duration retentionTtl) {
    String cleanResource = requireNonBlank(resourceKey, "resourceKey");
    if (fenceToken <= 0L) {
      throw new IllegalArgumentException("fenceToken must be positive");
    }
    requirePositiveDuration(retentionTtl, "retentionTtl");
    long ttlMs = Math.max(1L, retentionTtl.toMillis());
    Long advanced = redisTemplate.execute(
        ADVANCE_FENCE_SCRIPT,
        List.of(resourceFenceKey(cleanResource)),
        Long.toString(fenceToken),
        Long.toString(ttlMs));
    return Long.valueOf(1L).equals(advanced);
  }

  @Override
  public long currentFence(String resourceKey) {
    String cleanResource = requireNonBlank(resourceKey, "resourceKey");
    String raw = redisTemplate.opsForValue().get(resourceFenceKey(cleanResource));
    if (raw == null || raw.isBlank()) {
      return 0L;
    }
    try {
      return Long.parseLong(raw.trim());
    } catch (NumberFormatException ex) {
      return 0L;
    }
  }

  @Override
  public boolean isFenceCurrent(String resourceKey, long fenceToken) {
    return fenceToken > 0L && fenceToken >= currentFence(resourceKey);
  }

  /**
   * Returns the latest {@code fence_token} sequence issued for {@code key}, or {@code 0L} if never acquired.
   */
  public long currentLockFenceSequence(String key) {
    String cleanKey = requireNonBlank(key, "key");
    String raw = redisTemplate.opsForValue().get(fenceSequenceKey(cleanKey));
    if (raw == null || raw.isBlank()) {
      return 0L;
    }
    try {
      return Long.parseLong(raw.trim());
    } catch (NumberFormatException ex) {
      return 0L;
    }
  }

  String lockKey(String cleanKey) {
    return keyPrefix + cleanKey;
  }

  /**
   * Computes the companion monotonic sequence key guaranteed to hash to the exact same Redis
   * Cluster CRC16 slot as {@link #lockKey(String)}.
   */
  String fenceSequenceKey(String cleanKey) {
    String fullLockKey = lockKey(cleanKey);
    if (hasValidRedisHashTag(fullLockKey)) {
      return keyPrefix + "fence:" + cleanKey;
    }
    if (fullLockKey.indexOf('{') < 0 && fullLockKey.indexOf('}') < 0) {
      return keyPrefix + "fence:{" + fullLockKey + "}";
    }
    return keyPrefix + "fence:" + cleanKey;
  }

  private String resourceFenceKey(String cleanResourceKey) {
    return keyPrefix + "resource-fence:" + cleanResourceKey;
  }

  private static boolean hasValidRedisHashTag(String key) {
    int open = key.indexOf('{');
    if (open < 0) {
      return false;
    }
    int close = key.indexOf('}', open + 1);
    return close > open + 1;
  }

  private static void requirePositiveDuration(Duration duration, String field) {
    if (duration == null || duration.isZero() || duration.isNegative()) {
      throw new IllegalArgumentException(field + " must be positive");
    }
  }

  private static String requireNonBlank(String value, String field) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(field + " must not be blank");
    }
    return value.trim();
  }
}
