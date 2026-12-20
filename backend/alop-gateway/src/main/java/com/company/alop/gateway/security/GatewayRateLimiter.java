package com.company.alop.gateway.security;

import reactor.core.publisher.Mono;

/** Pluggable reactive rate-limiter SPI for Gateway edge protection (in-memory or distributed Redis). */
@FunctionalInterface
public interface GatewayRateLimiter {

  record Decision(boolean allowed, long retryAfterSeconds) {
    public static Decision permit() {
      return new Decision(true, 0L);
    }

    public static Decision reject(long retryAfterSeconds) {
      return new Decision(false, Math.max(1L, retryAfterSeconds));
    }
  }

  Mono<Decision> checkAndConsume(String key, int maxRequests, long windowSeconds, long nowEpochSeconds);
}
