package com.company.alop.gateway.security;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import reactor.core.publisher.Mono;

/** Bounded per-instance fixed-window rate limiter protecting Gateway against spoofed-IP OOM. */
public final class InMemoryGatewayRateLimiter implements GatewayRateLimiter {

  private final int maxEntries;
  private final ConcurrentHashMap<String, WindowBucket> buckets = new ConcurrentHashMap<>();

  public InMemoryGatewayRateLimiter(int maxEntries) {
    this.maxEntries = Math.max(10, maxEntries);
  }

  @Override
  public Mono<Decision> checkAndConsume(String key, int maxRequests, long windowSeconds, long nowEpochSeconds) {
    long safeWindow = Math.max(1L, windowSeconds);
    int safeMax = Math.max(1, maxRequests);
    long windowStart = (nowEpochSeconds / safeWindow) * safeWindow;

    if (!buckets.containsKey(key) && buckets.size() >= maxEntries) {
      evictExpired(windowStart);
      if (buckets.size() >= maxEntries) {
        return Mono.just(Decision.reject(safeWindow));
      }
    }

    WindowBucket updated = buckets.compute(key, (k, existing) -> {
      if (existing == null || existing.windowStart() != windowStart) {
        return new WindowBucket(windowStart, 1);
      }
      return new WindowBucket(windowStart, existing.count() + 1);
    });

    if (updated != null && updated.count() > safeMax) {
      long retryAfter = Math.max(1L, (windowStart + safeWindow) - nowEpochSeconds);
      return Mono.just(Decision.reject(retryAfter));
    }
    return Mono.just(Decision.permit());
  }

  private void evictExpired(long currentWindowStart) {
    Iterator<Map.Entry<String, WindowBucket>> it = buckets.entrySet().iterator();
    while (it.hasNext()) {
      if (it.next().getValue().windowStart() < currentWindowStart) {
        it.remove();
      }
    }
  }

  private record WindowBucket(long windowStart, int count) {}
}
