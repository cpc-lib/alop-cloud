package cc.ivera.alop.infra.infrastructure.geo;

import cc.ivera.alop.infra.application.service.GeoCodingService;
import java.util.List;
import java.util.Objects;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

/**
 * Distributed Redis atomic-Lua monthly quota store for multi-replica {@link GeoCodingService}
 * pods, eliminating per-JVM quota overshoot and restart resets (P1-4).
 */
public final class RedisGeoQuotaStore implements GeoCodingService.GeoQuotaStore {

  private static final String KEY_PREFIX = "alop:infra:geo:quota:";
  private static final long MONTHLY_TTL_SECONDS = 35L * 24L * 3600L;

  private static final DefaultRedisScript<Long> CONSUME_QUOTA_SCRIPT = new DefaultRedisScript<>(
      "local cur = tonumber(redis.call('GET', KEYS[1]) or '0')\n"
          + "if cur >= tonumber(ARGV[1]) then return -1 end\n"
          + "local nxt = redis.call('INCR', KEYS[1])\n"
          + "if nxt == 1 then redis.call('EXPIRE', KEYS[1], tonumber(ARGV[2])) end\n"
          + "return nxt\n",
      Long.class);

  private final StringRedisTemplate redisTemplate;
  private final GeoCodingService.InMemoryGeoQuotaStore fallback = new GeoCodingService.InMemoryGeoQuotaStore();

  public RedisGeoQuotaStore(StringRedisTemplate redisTemplate) {
    this.redisTemplate = Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
  }

  @Override
  public boolean tryConsume(String quotaKey, int monthlyQuota) {
    if (monthlyQuota <= 0) {
      return true;
    }
    try {
      Long res = redisTemplate.execute(
          CONSUME_QUOTA_SCRIPT,
          List.of(KEY_PREFIX + quotaKey),
          Integer.toString(monthlyQuota),
          Long.toString(MONTHLY_TTL_SECONDS));
      if (res == null) {
        return fallback.tryConsume(quotaKey, monthlyQuota);
      }
      return res > 0L;
    } catch (RuntimeException ex) {
      return fallback.tryConsume(quotaKey, monthlyQuota);
    }
  }

  @Override
  public long currentUsage(String quotaKey) {
    try {
      String raw = redisTemplate.opsForValue().get(KEY_PREFIX + quotaKey);
      if (raw == null || raw.isBlank()) {
        return 0L;
      }
      return Long.parseLong(raw.trim());
    } catch (RuntimeException ex) {
      return fallback.currentUsage(quotaKey);
    }
  }
}
