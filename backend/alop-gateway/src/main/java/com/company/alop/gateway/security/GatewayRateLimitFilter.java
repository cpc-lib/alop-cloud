package com.company.alop.gateway.security;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.util.Iterator;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.core.io.buffer.DataBuffer;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.server.reactive.ServerHttpResponse;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Bounded in-memory fixed-window rate limiter protecting auth login and callback endpoints
 * before JWT/IAM/Tenant checks execute. Uses direct socket peer IP by default to prevent
 * {@code X-Forwarded-For} spoofing unless explicitly enabled behind a trusted proxy.
 */
public final class GatewayRateLimitFilter implements GlobalFilter, Ordered {

  private static final Set<String> AUTH_LOGIN_PATHS = Set.of(
      "/api/admin/v1/auth/login",
      "/api/app/v1/auth/login");

  private final boolean enabled;
  private final int loginMaxRequests;
  private final int callbackMaxRequests;
  private final long windowSeconds;
  private final int maxEntries;
  private final boolean trustForwardedFor;
  private final Clock clock;
  private final ConcurrentHashMap<String, WindowBucket> buckets = new ConcurrentHashMap<>();

  public GatewayRateLimitFilter(
      boolean enabled,
      int loginMaxRequests,
      int callbackMaxRequests,
      long windowSeconds,
      int maxEntries,
      boolean trustForwardedFor,
      Clock clock) {
    this.enabled = enabled;
    this.loginMaxRequests = Math.max(1, loginMaxRequests);
    this.callbackMaxRequests = Math.max(1, callbackMaxRequests);
    this.windowSeconds = Math.max(1L, windowSeconds);
    this.maxEntries = Math.max(10, maxEntries);
    this.trustForwardedFor = trustForwardedFor;
    this.clock = Objects.requireNonNull(clock, "clock");
  }

  @Override
  public int getOrder() {
    return Ordered.HIGHEST_PRECEDENCE - 1;
  }

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    if (!enabled) {
      return chain.filter(exchange);
    }
    String path = exchange.getRequest().getPath().pathWithinApplication().value();
    BucketPolicy policy = resolvePolicy(path);
    if (policy == null) {
      return chain.filter(exchange);
    }
    String clientKey = policy.name() + "|" + resolveClientIp(exchange);
    long nowSec = clock.instant().getEpochSecond();
    long windowStart = (nowSec / windowSeconds) * windowSeconds;

    if (!buckets.containsKey(clientKey) && buckets.size() >= maxEntries) {
      evictExpired(windowStart);
      if (buckets.size() >= maxEntries) {
        return writeRateLimited(exchange, windowSeconds);
      }
    }

    WindowBucket updated = buckets.compute(clientKey, (key, existing) -> {
      if (existing == null || existing.windowStart() != windowStart) {
        return new WindowBucket(windowStart, 1);
      }
      return new WindowBucket(windowStart, existing.count() + 1);
    });

    if (updated != null && updated.count() > policy.maxRequests()) {
      long retryAfter = Math.max(1L, (windowStart + windowSeconds) - nowSec);
      return writeRateLimited(exchange, retryAfter);
    }
    return chain.filter(exchange);
  }

  private BucketPolicy resolvePolicy(String path) {
    if (path == null) {
      return null;
    }
    if (AUTH_LOGIN_PATHS.contains(path)) {
      return new BucketPolicy("login", loginMaxRequests);
    }
    if (path.startsWith("/api/callback/v1/") || path.startsWith("/callbacks/notification/")) {
      return new BucketPolicy("callback", callbackMaxRequests);
    }
    return null;
  }

  private String resolveClientIp(ServerWebExchange exchange) {
    if (trustForwardedFor) {
      String xff = exchange.getRequest().getHeaders().getFirst("X-Forwarded-For");
      if (xff != null && !xff.isBlank()) {
        int comma = xff.indexOf(',');
        String first = (comma >= 0 ? xff.substring(0, comma) : xff).trim();
        if (!first.isEmpty() && first.length() <= 64) {
          return first;
        }
      }
    }
    InetSocketAddress remote = exchange.getRequest().getRemoteAddress();
    if (remote != null && remote.getAddress() != null) {
      return remote.getAddress().getHostAddress();
    }
    return "unknown";
  }

  private void evictExpired(long currentWindowStart) {
    Iterator<Map.Entry<String, WindowBucket>> it = buckets.entrySet().iterator();
    while (it.hasNext()) {
      if (it.next().getValue().windowStart() < currentWindowStart) {
        it.remove();
      }
    }
  }

  private static Mono<Void> writeRateLimited(ServerWebExchange exchange, long retryAfterSeconds) {
    ServerHttpResponse response = exchange.getResponse();
    response.setStatusCode(HttpStatus.TOO_MANY_REQUESTS);
    response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
    response.getHeaders().set(HttpHeaders.RETRY_AFTER, Long.toString(retryAfterSeconds));
    byte[] body = "{\"code\":\"RATE_LIMITED\"}".getBytes(StandardCharsets.UTF_8);
    DataBuffer buffer = response.bufferFactory().wrap(body);
    return response.writeWith(Mono.just(buffer));
  }

  private record BucketPolicy(String name, int maxRequests) {}

  private record WindowBucket(long windowStart, int count) {}
}
