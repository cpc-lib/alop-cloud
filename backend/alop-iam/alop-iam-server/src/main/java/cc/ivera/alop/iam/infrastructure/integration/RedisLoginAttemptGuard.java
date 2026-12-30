package cc.ivera.alop.iam.infrastructure.integration;

import cc.ivera.alop.iam.application.service.AuthRefreshTokenStore;
import cc.ivera.alop.iam.application.service.AuthSessionUnavailableException;
import cc.ivera.alop.iam.application.service.LoginAttemptGuard;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/**
 * Redis-backed account login failure tracker and temporary lockout guard.
 * Hashes account identifiers before constructing Redis keys to avoid key injection or PII leakage.
 * Uses a single atomic Lua script for {@link #recordFailure} so INCR, TTL, lockout, and cleanup
 * never split across concurrent logins.
 */
public class RedisLoginAttemptGuard implements LoginAttemptGuard {

  private static final String FAIL_PREFIX = "alop:iam:login:fail:";
  private static final String LOCK_PREFIX = "alop:iam:login:lock:";

  private static final DefaultRedisScript<Long> RECORD_FAILURE_SCRIPT = new DefaultRedisScript<>(
      "local cnt = redis.call('INCR', KEYS[1])\n"
          + "if cnt == 1 then redis.call('PEXPIRE', KEYS[1], tonumber(ARGV[1])) end\n"
          + "if cnt >= tonumber(ARGV[2]) then\n"
          + "  redis.call('SET', KEYS[2], '1', 'PX', tonumber(ARGV[3]))\n"
          + "  redis.call('DEL', KEYS[1])\n"
          + "end\n"
          + "return cnt\n",
      Long.class);

  private final StringRedisTemplate redisTemplate;
  private final int maxFailedAttempts;
  private final Duration failureWindow;
  private final Duration lockoutDuration;

  public RedisLoginAttemptGuard(
      StringRedisTemplate redisTemplate,
      int maxFailedAttempts,
      Duration failureWindow,
      Duration lockoutDuration) {
    this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
    this.maxFailedAttempts = Math.max(1, maxFailedAttempts);
    this.failureWindow = Objects.requireNonNull(failureWindow, "failureWindow must not be null");
    this.lockoutDuration = Objects.requireNonNull(lockoutDuration, "lockoutDuration must not be null");
  }

  @Override
  public boolean isLocked(String accountKey) {
    String hashed = AuthRefreshTokenStore.normalizeAccountKey(accountKey);
    try {
      Boolean exists = redisTemplate.hasKey(LOCK_PREFIX + hashed);
      if (exists == null) {
        throw new AuthSessionUnavailableException("Redis returned null for lockout check", null);
      }
      return exists;
    } catch (AuthSessionUnavailableException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new AuthSessionUnavailableException("Failed to check login lockout in Redis", ex);
    }
  }

  @Override
  public void recordFailure(String accountKey) {
    String hashed = AuthRefreshTokenStore.normalizeAccountKey(accountKey);
    String failKey = FAIL_PREFIX + hashed;
    String lockKey = LOCK_PREFIX + hashed;
    try {
      Long count = redisTemplate.execute(
          RECORD_FAILURE_SCRIPT,
          List.of(failKey, lockKey),
          Long.toString(Math.max(1L, failureWindow.toMillis())),
          Integer.toString(maxFailedAttempts),
          Long.toString(Math.max(1L, lockoutDuration.toMillis())));
      if (count == null) {
        throw new AuthSessionUnavailableException("Redis returned null for atomic login failure script", null);
      }
    } catch (AuthSessionUnavailableException ex) {
      throw ex;
    } catch (Exception ex) {
      throw new AuthSessionUnavailableException("Failed to record login failure in Redis", ex);
    }
  }

  @Override
  public void clearFailures(String accountKey) {
    String hashed = AuthRefreshTokenStore.normalizeAccountKey(accountKey);
    try {
      redisTemplate.delete(FAIL_PREFIX + hashed);
      redisTemplate.delete(LOCK_PREFIX + hashed);
    } catch (Exception ex) {
      throw new AuthSessionUnavailableException("Failed to clear login failures in Redis", ex);
    }
  }
}
