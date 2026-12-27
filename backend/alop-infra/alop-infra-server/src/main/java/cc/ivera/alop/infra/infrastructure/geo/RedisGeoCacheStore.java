package cc.ivera.alop.infra.infrastructure.geo;

import cc.ivera.alop.infra.application.service.GeoCodingService.InMemoryGeoCacheStore;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoCacheStore;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.GeoResult;
import cc.ivera.alop.infra.domain.geo.GeoCodingModels.PoiAroundResult;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Clock;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Distributed Redis-backed cache for AMap geocode/regeo/POI responses so multi-replica
 * alop-infra pods share cache entries and avoid burning quota twice.
 * Degrades cleanly to an in-memory bounded cache if Redis is unavailable or serialization fails.
 */
public class RedisGeoCacheStore implements GeoCacheStore {

  private static final Logger log = LoggerFactory.getLogger(RedisGeoCacheStore.class);
  public static final String KEY_PREFIX = "alop:geo:v1:";

  private final StringRedisTemplate redisTemplate;
  private final ObjectMapper objectMapper;
  private final InMemoryGeoCacheStore fallback;

  public RedisGeoCacheStore(StringRedisTemplate redisTemplate, ObjectMapper objectMapper, Clock clock) {
    this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
    this.objectMapper = Objects.requireNonNull(objectMapper, "objectMapper must not be null");
    this.fallback = new InMemoryGeoCacheStore(Objects.requireNonNull(clock, "clock must not be null"));
  }

  @Override
  public Optional<GeoResult> getGeo(String key) {
    String redisKey = KEY_PREFIX + key;
    try {
      String json = redisTemplate.opsForValue().get(redisKey);
      if (json != null && !json.isBlank()) {
        return Optional.of(objectMapper.readValue(json, GeoResult.class));
      }
    } catch (Exception ex) {
      log.warn("Redis geo cache read failed for key={}, falling back to local memory: {}", key, ex.getMessage());
    }
    return fallback.getGeo(key);
  }

  @Override
  public void putGeo(String key, GeoResult result, Duration ttl) {
    String redisKey = KEY_PREFIX + key;
    try {
      String json = objectMapper.writeValueAsString(result);
      redisTemplate.opsForValue().set(redisKey, json, ttl);
    } catch (Exception ex) {
      log.warn("Redis geo cache write failed for key={}, caching locally: {}", key, ex.getMessage());
    }
    fallback.putGeo(key, result, ttl);
  }

  @Override
  public Optional<PoiAroundResult> getPoi(String key) {
    String redisKey = KEY_PREFIX + key;
    try {
      String json = redisTemplate.opsForValue().get(redisKey);
      if (json != null && !json.isBlank()) {
        return Optional.of(objectMapper.readValue(json, PoiAroundResult.class));
      }
    } catch (Exception ex) {
      log.warn("Redis POI cache read failed for key={}, falling back to local memory: {}", key, ex.getMessage());
    }
    return fallback.getPoi(key);
  }

  @Override
  public void putPoi(String key, PoiAroundResult result, Duration ttl) {
    String redisKey = KEY_PREFIX + key;
    try {
      String json = objectMapper.writeValueAsString(result);
      redisTemplate.opsForValue().set(redisKey, json, ttl);
    } catch (Exception ex) {
      log.warn("Redis POI cache write failed for key={}, caching locally: {}", key, ex.getMessage());
    }
    fallback.putPoi(key, result, ttl);
  }

  @Override
  public int size() {
    // Avoid blocking Redis KEYS in production; report local fallback cache entries.
    return fallback.size();
  }

  @Override
  public String backend() {
    return "REDIS";
  }
}
