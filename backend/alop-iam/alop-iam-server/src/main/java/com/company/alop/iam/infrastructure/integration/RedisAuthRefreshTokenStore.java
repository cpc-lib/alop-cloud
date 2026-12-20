package com.company.alop.iam.infrastructure.integration;

import com.company.alop.iam.application.service.AuthRefreshTokenStore;
import com.company.alop.iam.application.service.AuthSessionUnavailableException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Redis-backed single-use rotating refresh token store using atomic {@code GETDEL}.
 */
public class RedisAuthRefreshTokenStore implements AuthRefreshTokenStore {

  private static final String KEY_PREFIX = "alop:iam:refresh:";

  private final StringRedisTemplate redisTemplate;
  private final ObjectMapper objectMapper;

  public RedisAuthRefreshTokenStore(StringRedisTemplate redisTemplate) {
    this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
    this.objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
  }

  @Override
  public void save(String tokenHash, RefreshSession session, Duration ttl) {
    if (tokenHash == null || tokenHash.isBlank()) {
      throw new IllegalArgumentException("tokenHash must not be blank");
    }
    Objects.requireNonNull(session, "session must not be null");
    Objects.requireNonNull(ttl, "ttl must not be null");
    try {
      String json = objectMapper.writeValueAsString(session);
      redisTemplate.opsForValue().set(key(tokenHash), json, ttl);
    } catch (Exception ex) {
      throw new AuthSessionUnavailableException("Failed to persist refresh token in Redis", ex);
    }
  }

  @Override
  public Optional<RefreshSession> consume(String tokenHash) {
    if (tokenHash == null || tokenHash.isBlank()) {
      return Optional.empty();
    }
    try {
      String json = redisTemplate.opsForValue().getAndDelete(key(tokenHash));
      if (json == null || json.isBlank()) {
        return Optional.empty();
      }
      return Optional.of(objectMapper.readValue(json, RefreshSession.class));
    } catch (Exception ex) {
      throw new AuthSessionUnavailableException("Failed to consume refresh token from Redis", ex);
    }
  }

  @Override
  public void revoke(String tokenHash) {
    if (tokenHash == null || tokenHash.isBlank()) {
      return;
    }
    try {
      redisTemplate.delete(key(tokenHash));
    } catch (Exception ex) {
      throw new AuthSessionUnavailableException("Failed to revoke refresh token in Redis", ex);
    }
  }

  private static String key(String tokenHash) {
    return KEY_PREFIX + tokenHash;
  }
}
