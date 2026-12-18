package com.company.alop.iam.infrastructure.integration;

import com.company.alop.iam.application.service.AuthSession;
import com.company.alop.iam.application.service.AuthSessionStore;
import com.company.alop.iam.application.service.AuthSessionUnavailableException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Redis-backed fail-closed session store for IAM login/logout and live membership verification.
 */
public class RedisAuthSessionStore implements AuthSessionStore {

  private static final String KEY_PREFIX = "alop:iam:session:";

  private final StringRedisTemplate redisTemplate;
  private final ObjectMapper objectMapper;

  public RedisAuthSessionStore(StringRedisTemplate redisTemplate) {
    this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
    this.objectMapper = new ObjectMapper().registerModule(new JavaTimeModule());
  }

  @Override
  public void save(AuthSession session, Duration ttl) {
    Objects.requireNonNull(session, "session must not be null");
    Objects.requireNonNull(ttl, "ttl must not be null");
    try {
      String json = objectMapper.writeValueAsString(session);
      redisTemplate.opsForValue().set(key(session.sessionId()), json, ttl);
    } catch (Exception ex) {
      throw new AuthSessionUnavailableException("Failed to persist auth session in Redis", ex);
    }
  }

  @Override
  public Optional<AuthSession> find(String sessionId) {
    if (sessionId == null || sessionId.isBlank()) {
      return Optional.empty();
    }
    try {
      String json = redisTemplate.opsForValue().get(key(sessionId));
      if (json == null || json.isBlank()) {
        return Optional.empty();
      }
      return Optional.of(objectMapper.readValue(json, AuthSession.class));
    } catch (Exception ex) {
      throw new AuthSessionUnavailableException("Failed to read auth session from Redis", ex);
    }
  }

  @Override
  public void revoke(String sessionId) {
    if (sessionId == null || sessionId.isBlank()) {
      return;
    }
    try {
      redisTemplate.delete(key(sessionId));
    } catch (Exception ex) {
      throw new AuthSessionUnavailableException("Failed to revoke auth session in Redis", ex);
    }
  }

  private static String key(String sessionId) {
    return KEY_PREFIX + sessionId;
  }
}
