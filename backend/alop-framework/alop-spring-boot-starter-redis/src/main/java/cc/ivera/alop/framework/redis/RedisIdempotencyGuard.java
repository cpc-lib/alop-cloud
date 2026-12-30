package cc.ivera.alop.framework.redis;

import cc.ivera.alop.framework.idempotency.IdempotencyGuard;
import cc.ivera.alop.framework.idempotency.IdempotencyKey;
import cc.ivera.alop.framework.idempotency.IdempotencyRecord;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/**
 * Multi-replica {@link IdempotencyGuard} backed by atomic Redis Lua scripts providing
 * cross-pod {@code ACQUIRED} / {@code IN_PROGRESS} / {@code REPLAY} / {@code CONFLICT}
 * semantics with {@code executionToken} fencing and failed-attempt re-acquisition.
 */
public final class RedisIdempotencyGuard implements IdempotencyGuard {

  private static final List<String> HASH_FIELDS = List.of(
      "payloadHash", "status", "resultReference", "createdAtMs", "expiresAtMs", "executionToken");

  @SuppressWarnings("rawtypes")
  private static final DefaultRedisScript<List> TRY_ACQUIRE_SCRIPT = new DefaultRedisScript<>(
      "local cur = redis.call('HMGET', KEYS[1], 'payloadHash', 'status', 'resultReference', 'createdAtMs', 'expiresAtMs', 'executionToken') "
          + "local curHash = cur[1] "
          + "local curStatus = cur[2] "
          + "local curRef = cur[3] or '' "
          + "local curCreated = cur[4] "
          + "local curExpires = cur[5] "
          + "local curToken = cur[6] or '' "
          + "local nowMs = tonumber(ARGV[2]) "
          + "if (not curStatus) or (not curExpires) or tonumber(curExpires) <= nowMs or curStatus == 'FAILED' then "
          + "  redis.call('HSET', KEYS[1], "
          + "    'payloadHash', ARGV[1], "
          + "    'status', 'PROCESSING', "
          + "    'resultReference', '', "
          + "    'createdAtMs', ARGV[2], "
          + "    'expiresAtMs', ARGV[3], "
          + "    'executionToken', ARGV[4]) "
          + "  redis.call('PEXPIRE', KEYS[1], tonumber(ARGV[5])) "
          + "  return {'ACQUIRED', ARGV[1], 'PROCESSING', '', ARGV[2], ARGV[3], ARGV[4]} "
          + "end "
          + "if curHash ~= ARGV[1] then "
          + "  return {'CONFLICT', curHash, curStatus, curRef, curCreated, curExpires, curToken} "
          + "elseif curStatus == 'PROCESSING' then "
          + "  return {'IN_PROGRESS', curHash, curStatus, curRef, curCreated, curExpires, curToken} "
          + "else "
          + "  return {'REPLAY', curHash, curStatus, curRef, curCreated, curExpires, curToken} "
          + "end",
      List.class);

  @SuppressWarnings("rawtypes")
  private static final DefaultRedisScript<List> TRANSITION_SCRIPT = new DefaultRedisScript<>(
      "local cur = redis.call('HMGET', KEYS[1], 'payloadHash', 'status', 'resultReference', 'createdAtMs', 'expiresAtMs', 'executionToken') "
          + "local curHash = cur[1] "
          + "local curStatus = cur[2] "
          + "local curCreated = cur[4] "
          + "local curExpires = cur[5] "
          + "local curToken = cur[6] or '' "
          + "if (not curStatus) or (not curExpires) then return {} end "
          + "if tonumber(curExpires) <= tonumber(ARGV[4]) then "
          + "  redis.call('DEL', KEYS[1]) "
          + "  return {} "
          + "end "
          + "if ARGV[1] ~= '' and curToken ~= ARGV[1] then "
          + "  return {} "
          + "end "
          + "redis.call('HSET', KEYS[1], 'status', ARGV[2], 'resultReference', ARGV[3]) "
          + "return {curHash, ARGV[2], ARGV[3], curCreated, curExpires, curToken}",
      List.class);

  private final StringRedisTemplate redisTemplate;
  private final String keyPrefix;

  public RedisIdempotencyGuard(StringRedisTemplate redisTemplate) {
    this(redisTemplate, "alop:idempotency:");
  }

  public RedisIdempotencyGuard(StringRedisTemplate redisTemplate, String keyPrefix) {
    this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
    this.keyPrefix = (keyPrefix == null || keyPrefix.isBlank()) ? "alop:idempotency:" : keyPrefix.trim();
  }

  @Override
  public CheckResult tryAcquire(IdempotencyKey key, String payloadHash, Instant now, Duration ttl) {
    Objects.requireNonNull(key, "key must not be null");
    if (payloadHash == null || payloadHash.isBlank()) {
      throw new IllegalArgumentException("payloadHash must not be blank");
    }
    Objects.requireNonNull(now, "now must not be null");
    if (ttl == null || ttl.isZero() || ttl.isNegative()) {
      throw new IllegalArgumentException("ttl must be positive");
    }
    long ttlMs = Math.max(1L, ttl.toMillis());
    long nowMs = now.toEpochMilli();
    long expiresMs = now.plusMillis(ttlMs).toEpochMilli();
    String token = UUID.randomUUID().toString();
    String normalizedHash = payloadHash.trim();

    List<?> raw = redisTemplate.execute(
        TRY_ACQUIRE_SCRIPT,
        List.of(redisKey(key)),
        normalizedHash,
        Long.toString(nowMs),
        Long.toString(expiresMs),
        token,
        Long.toString(ttlMs));
    if (raw == null || raw.size() < 7) {
      throw new IllegalStateException("Unexpected Redis tryAcquire response");
    }
    Decision decision = Decision.valueOf(String.valueOf(raw.get(0)));
    IdempotencyRecord record = new IdempotencyRecord(
        key,
        String.valueOf(raw.get(1)),
        IdempotencyRecord.Status.valueOf(String.valueOf(raw.get(2))),
        raw.get(3) == null ? "" : String.valueOf(raw.get(3)),
        Instant.ofEpochMilli(Long.parseLong(String.valueOf(raw.get(4)))),
        Instant.ofEpochMilli(Long.parseLong(String.valueOf(raw.get(5)))),
        raw.get(6) == null ? "" : String.valueOf(raw.get(6)));
    return new CheckResult(decision, record);
  }

  @Override
  public Optional<IdempotencyRecord> complete(IdempotencyKey key, String resultReference, Instant now) {
    return transition(key, "", IdempotencyRecord.Status.COMPLETED, resultReference, now);
  }

  @Override
  public Optional<IdempotencyRecord> complete(
      IdempotencyKey key, String executionToken, String resultReference, Instant now) {
    Objects.requireNonNull(executionToken, "executionToken must not be null");
    return transition(key, executionToken.trim(), IdempotencyRecord.Status.COMPLETED, resultReference, now);
  }

  @Override
  public Optional<IdempotencyRecord> fail(IdempotencyKey key, String errorReference, Instant now) {
    return transition(key, "", IdempotencyRecord.Status.FAILED, errorReference, now);
  }

  @Override
  public Optional<IdempotencyRecord> fail(
      IdempotencyKey key, String executionToken, String errorReference, Instant now) {
    Objects.requireNonNull(executionToken, "executionToken must not be null");
    return transition(key, executionToken.trim(), IdempotencyRecord.Status.FAILED, errorReference, now);
  }

  @Override
  public Optional<IdempotencyRecord> find(IdempotencyKey key) {
    Objects.requireNonNull(key, "key must not be null");
    List<Object> vals = redisTemplate.opsForHash().multiGet(redisKey(key), List.copyOf(HASH_FIELDS));
    if (vals == null || vals.size() < 6 || vals.get(0) == null || vals.get(1) == null
        || vals.get(3) == null || vals.get(4) == null) {
      return Optional.empty();
    }
    return Optional.of(new IdempotencyRecord(
        key,
        String.valueOf(vals.get(0)),
        IdempotencyRecord.Status.valueOf(String.valueOf(vals.get(1))),
        vals.get(2) == null ? "" : String.valueOf(vals.get(2)),
        Instant.ofEpochMilli(Long.parseLong(String.valueOf(vals.get(3)))),
        Instant.ofEpochMilli(Long.parseLong(String.valueOf(vals.get(4)))),
        vals.get(5) == null ? "" : String.valueOf(vals.get(5))));
  }

  private Optional<IdempotencyRecord> transition(
      IdempotencyKey key,
      String expectedToken,
      IdempotencyRecord.Status targetStatus,
      String reference,
      Instant now) {
    Objects.requireNonNull(key, "key must not be null");
    Objects.requireNonNull(now, "now must not be null");
    List<?> raw = redisTemplate.execute(
        TRANSITION_SCRIPT,
        List.of(redisKey(key)),
        expectedToken == null ? "" : expectedToken,
        targetStatus.name(),
        reference == null ? "" : reference.trim(),
        Long.toString(now.toEpochMilli()));
    if (raw == null || raw.size() < 6) {
      return Optional.empty();
    }
    return Optional.of(new IdempotencyRecord(
        key,
        String.valueOf(raw.get(0)),
        IdempotencyRecord.Status.valueOf(String.valueOf(raw.get(1))),
        raw.get(2) == null ? "" : String.valueOf(raw.get(2)),
        Instant.ofEpochMilli(Long.parseLong(String.valueOf(raw.get(3)))),
        Instant.ofEpochMilli(Long.parseLong(String.valueOf(raw.get(4)))),
        raw.get(5) == null ? "" : String.valueOf(raw.get(5))));
  }

  private String redisKey(IdempotencyKey key) {
    return keyPrefix + key.canonical();
  }
}
