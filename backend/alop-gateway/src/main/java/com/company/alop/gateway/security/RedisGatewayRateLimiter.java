package com.company.alop.gateway.security;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Objects;
import java.util.function.BiFunction;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import reactor.core.publisher.Mono;

/**
 * Multi-replica distributed fixed-window rate limiter backed by atomic Redis Lua {@code INCR + EXPIRE}.
 * Hashes client keys with SHA-256 to avoid Redis key injection or oversized IPv6 headers, and falls
 * back to a bounded {@link InMemoryGatewayRateLimiter} on transient Redis errors.
 */
public final class RedisGatewayRateLimiter implements GatewayRateLimiter {

  private static final DefaultRedisScript<Long> FIXED_WINDOW_SCRIPT = new DefaultRedisScript<>(
      "local c = redis.call('INCR', KEYS[1]) if c == 1 then redis.call('EXPIRE', KEYS[1], ARGV[1]) end return c",
      Long.class);

  private final BiFunction<String, Long, Mono<Long>> incrementer;
  private final GatewayRateLimiter fallback;

  public RedisGatewayRateLimiter(ReactiveStringRedisTemplate redisTemplate, GatewayRateLimiter fallback) {
    Objects.requireNonNull(redisTemplate, "redisTemplate must not be null");
    this.incrementer = (key, ttlSeconds) -> redisTemplate
        .execute(FIXED_WINDOW_SCRIPT, List.of(key), Long.toString(ttlSeconds))
        .next();
    this.fallback = Objects.requireNonNull(fallback, "fallback must not be null");
  }

  RedisGatewayRateLimiter(BiFunction<String, Long, Mono<Long>> incrementer, GatewayRateLimiter fallback) {
    this.incrementer = Objects.requireNonNull(incrementer, "incrementer must not be null");
    this.fallback = Objects.requireNonNull(fallback, "fallback must not be null");
  }

  @Override
  public Mono<Decision> checkAndConsume(String key, int maxRequests, long windowSeconds, long nowEpochSeconds) {
    long safeWindow = Math.max(1L, windowSeconds);
    int safeMax = Math.max(1, maxRequests);
    long windowStart = (nowEpochSeconds / safeWindow) * safeWindow;
    String redisKey = "alop:gw:rl:" + sha256Prefix(key) + ":" + windowStart;

    return incrementer.apply(redisKey, safeWindow + 1L)
        .map(count -> {
          if (count > safeMax) {
            long retryAfter = Math.max(1L, (windowStart + safeWindow) - nowEpochSeconds);
            return Decision.reject(retryAfter);
          }
          return Decision.permit();
        })
        .onErrorResume(ex -> fallback.checkAndConsume(key, safeMax, safeWindow, nowEpochSeconds))
        .switchIfEmpty(Mono.defer(() -> fallback.checkAndConsume(key, safeMax, safeWindow, nowEpochSeconds)));
  }

  static String sha256Prefix(String raw) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(md.digest((raw == null ? "" : raw).getBytes(StandardCharsets.UTF_8)))
          .substring(0, 24);
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException(ex);
    }
  }
}
