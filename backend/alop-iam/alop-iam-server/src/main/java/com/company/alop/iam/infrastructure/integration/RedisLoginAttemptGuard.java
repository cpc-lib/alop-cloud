package com.company.alop.iam.infrastructure.integration;

import com.company.alop.iam.application.service.AuthRefreshTokenStore;
import com.company.alop.iam.application.service.AuthSessionUnavailableException;
import com.company.alop.iam.application.service.LoginAttemptGuard;
import java.time.Duration;
import java.util.Objects;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Redis-backed account login failure tracker and temporary lockout guard.
 * Hashes account identifiers before constructing Redis keys to avoid key injection or PII leakage.
 */
public class RedisLoginAttemptGuard implements LoginAttemptGuard {

  private static final String FAIL_PREFIX = "alop:iam:login:fail:";
  private static final String LOCK_PREFIX = "alop:iam:login:lock:";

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
    try {
      Long count = redisTemplate.opsForValue().increment(failKey);
      if (count == null) {
        throw new AuthSessionUnavailableException("Redis returned null for login failure increment", null);
      }
      if (count == 1L) {
        redisTemplate.expire(failKey, failureWindow);
      }
      if (count >= maxFailedAttempts) {
        redisTemplate.opsForValue().set(LOCK_PREFIX + hashed, "1", lockoutDuration);
        redisTemplate.delete(failKey);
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
