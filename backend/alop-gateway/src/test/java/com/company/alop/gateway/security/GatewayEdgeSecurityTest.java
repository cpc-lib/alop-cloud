package com.company.alop.gateway.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.net.InetSocketAddress;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.mock.http.server.reactive.MockServerHttpRequest;
import org.springframework.mock.web.server.MockServerWebExchange;
import org.springframework.security.oauth2.jwt.Jwt;
import com.company.alop.framework.common.tenant.TenantContext;
import reactor.core.publisher.Mono;

class GatewayEdgeSecurityTest {

  private static final Instant NOW = Instant.parse("2026-12-19T12:00:00Z");

  @Test
  void setsHardenedSecurityHeadersOnCommit() {
    GatewaySecurityHeadersFilter filter = new GatewaySecurityHeadersFilter();
    MockServerWebExchange exchange = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/admin/v1/assets").build());
    GatewayFilterChain chain = ex -> ex.getResponse().setComplete();

    filter.filter(exchange, chain).block();

    HttpHeaders headers = exchange.getResponse().getHeaders();
    assertEquals("nosniff", headers.getFirst("X-Content-Type-Options"));
    assertEquals("DENY", headers.getFirst("X-Frame-Options"));
    assertEquals("no-referrer", headers.getFirst("Referrer-Policy"));
    assertEquals("default-src 'none'; frame-ancestors 'none'", headers.getFirst("Content-Security-Policy"));
  }

  @Test
  void rateLimitsAuthLoginAndReturnsRetryAfterAndIgnoresUntrustedForwardedFor() {
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    GatewayRateLimitFilter filter = new GatewayRateLimitFilter(true, 2, 10, 60, 100, false, clock);
    GatewayFilterChain chain = ex -> {
      ex.getResponse().setStatusCode(HttpStatus.OK);
      return Mono.empty();
    };

    for (int i = 0; i < 2; i++) {
      MockServerWebExchange ok = MockServerWebExchange.from(
          MockServerHttpRequest.post("/api/admin/v1/auth/login")
              .remoteAddress(new InetSocketAddress("10.0.0.1", 12345))
              .header("X-Forwarded-For", "198.51.100." + i)
              .build());
      filter.filter(ok, chain).block();
      assertEquals(HttpStatus.OK, ok.getResponse().getStatusCode());
    }

    MockServerWebExchange limited = MockServerWebExchange.from(
        MockServerHttpRequest.post("/api/admin/v1/auth/login")
            .remoteAddress(new InetSocketAddress("10.0.0.1", 12345))
            .header("X-Forwarded-For", "203.0.113.99")
            .build());
    filter.filter(limited, chain).block();
    assertEquals(HttpStatus.TOO_MANY_REQUESTS, limited.getResponse().getStatusCode());
    assertEquals("60", limited.getResponse().getHeaders().getFirst(HttpHeaders.RETRY_AFTER));
  }

  @Test
  void parsesExplicitCorsOriginsAndRejectsWildcards() {
    assertTrue(GatewayEdgeSecurityConfiguration.parseOrigins("").isEmpty());
    assertEquals(
        List.of("https://admin.alop.local", "https://app.alop.local"),
        GatewayEdgeSecurityConfiguration.parseOrigins("https://admin.alop.local, https://app.alop.local"));
    assertThrows(IllegalArgumentException.class,
        () -> GatewayEdgeSecurityConfiguration.parseOrigins("*"));
    assertThrows(IllegalArgumentException.class,
        () -> GatewayEdgeSecurityConfiguration.parseOrigins("https://*.alop.local"));
  }

  @Test
  void recordsGatewayAuthMetricsForPublicRejectedAndAdmittedRequests() {
    SimpleMeterRegistry registry = new SimpleMeterRegistry();
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    Jwt jwt = Jwt.withTokenValue("tok")
        .header("alg", "RS256")
        .claim("iss", "https://iam.alop.internal")
        .claim("aud", List.of("alop-api"))
        .claim("sub", "42")
        .claim("tenantId", 100L)
        .claim("membershipId", 1001L)
        .claim("exp", NOW.plusSeconds(300))
        .build();
    GatewayJwtTenantFilter filter = new GatewayJwtTenantFilter(
        token -> Mono.just(jwt),
        (j, tenantId) -> Mono.just(new TenantContext(tenantId, 1001L, 42L)),
        tenantId -> Mono.empty(),
        "https://iam.alop.internal",
        "alop-api",
        clock,
        new GatewayAuthRoutePolicy(List.of("/api/admin/v1/auth/login")),
        new GatewayAuthRoutePolicy(List.of()),
        registry);
    GatewayFilterChain chain = ex -> Mono.empty();

    filter.filter(MockServerWebExchange.from(MockServerHttpRequest.post("/api/admin/v1/auth/login").build()), chain).block();
    filter.filter(MockServerWebExchange.from(MockServerHttpRequest.get("/api/admin/v1/assets").build()), chain).block();
    filter.filter(MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/admin/v1/assets")
            .header(HttpHeaders.AUTHORIZATION, "Bearer tok")
            .header("X-Tenant-Id", "100")
            .build()), chain).block();

    assertEquals(1.0, registry.counter("alop.gateway.auth.requests", "outcome", "public", "reason", "none").count());
    assertEquals(1.0, registry.counter("alop.gateway.auth.requests", "outcome", "rejected", "reason", "missing_context").count());
    assertEquals(1.0, registry.counter("alop.gateway.auth.requests", "outcome", "admitted", "reason", "none").count());
    assertEquals(1L, registry.timer("alop.gateway.auth.duration", "outcome", "admitted").count());
  }

  @Test
  void redisRateLimiterEnforcesWindowHashesKeyAndFallsBackOnError() {
    java.util.concurrent.atomic.AtomicInteger seq = new java.util.concurrent.atomic.AtomicInteger();
    java.util.concurrent.atomic.AtomicReference<String> seenKey = new java.util.concurrent.atomic.AtomicReference<>();
    var fallback = new InMemoryGatewayRateLimiter(100);
    var limiter = new RedisGatewayRateLimiter((key, ttl) -> {
      seenKey.set(key);
      assertEquals(61L, ttl);
      return Mono.just((long) seq.incrementAndGet());
    }, fallback);

    assertTrue(limiter.checkAndConsume("login|10.0.0.1", 2, 60, NOW.getEpochSecond()).block().allowed());
    assertTrue(limiter.checkAndConsume("login|10.0.0.1", 2, 60, NOW.getEpochSecond()).block().allowed());
    var rejected = limiter.checkAndConsume("login|10.0.0.1", 2, 60, NOW.getEpochSecond()).block();
    assertEquals(false, rejected.allowed());
    assertEquals(60L, rejected.retryAfterSeconds());
    assertTrue(seenKey.get().startsWith("alop:gw:rl:"));
    assertEquals(false, seenKey.get().contains("10.0.0.1"));

    // On Redis error, falls back to bounded in-memory limiter rather than allowing unbounded traffic
    var degraded = new RedisGatewayRateLimiter((key, ttl) -> Mono.error(new RuntimeException("redis down")),
        new InMemoryGatewayRateLimiter(100));
    assertTrue(degraded.checkAndConsume("login|10.0.0.2", 1, 60, NOW.getEpochSecond()).block().allowed());
    assertEquals(false, degraded.checkAndConsume("login|10.0.0.2", 1, 60, NOW.getEpochSecond()).block().allowed());
  }

  @Test
  void acceptsSessionCookieAndEnforcesDoubleSubmitCsrfOnStateChangingRequests() {
    Clock clock = Clock.fixed(NOW, ZoneOffset.UTC);
    Jwt jwt = Jwt.withTokenValue("tok-cookie")
        .header("alg", "RS256")
        .claim("iss", "https://iam.alop.internal")
        .claim("aud", List.of("alop-api"))
        .claim("sub", "42")
        .claim("tenantId", 100L)
        .claim("membershipId", 1001L)
        .claim("exp", NOW.plusSeconds(300))
        .build();
    GatewayJwtTenantFilter filter = new GatewayJwtTenantFilter(
        token -> Mono.just(jwt),
        (j, tenantId) -> Mono.just(new TenantContext(tenantId, 1001L, 42L)),
        tenantId -> Mono.empty(),
        "https://iam.alop.internal",
        "alop-api",
        clock,
        new GatewayAuthRoutePolicy(List.of("/api/admin/v1/auth/login")),
        new GatewayAuthRoutePolicy(List.of()),
        null);

    java.util.concurrent.atomic.AtomicReference<String> forwardedAuth = new java.util.concurrent.atomic.AtomicReference<>();
    GatewayFilterChain chain = ex -> {
      forwardedAuth.set(ex.getRequest().getHeaders().getFirst(HttpHeaders.AUTHORIZATION));
      ex.getResponse().setStatusCode(HttpStatus.OK);
      return Mono.empty();
    };

    // GET with session cookie succeeds and injects Bearer token for downstream
    MockServerWebExchange getEx = MockServerWebExchange.from(
        MockServerHttpRequest.get("/api/admin/v1/assets")
            .header("X-Tenant-Id", "100")
            .cookie(new org.springframework.http.HttpCookie("alop_session", "tok-cookie"))
            .build());
    filter.filter(getEx, chain).block();
    assertEquals(HttpStatus.OK, getEx.getResponse().getStatusCode());
    assertEquals("Bearer tok-cookie", forwardedAuth.get());

    // POST with session cookie and missing/mismatched CSRF token rejected 403
    MockServerWebExchange badCsrf = MockServerWebExchange.from(
        MockServerHttpRequest.post("/api/admin/v1/assets")
            .header("X-Tenant-Id", "100")
            .cookie(new org.springframework.http.HttpCookie("alop_session", "tok-cookie"),
                new org.springframework.http.HttpCookie("alop_csrf", "csrf-123"))
            .header("X-CSRF-Token", "wrong")
            .build());
    filter.filter(badCsrf, chain).block();
    assertEquals(HttpStatus.FORBIDDEN, badCsrf.getResponse().getStatusCode());

    // POST with matching CSRF token admitted
    MockServerWebExchange okCsrf = MockServerWebExchange.from(
        MockServerHttpRequest.post("/api/admin/v1/assets")
            .header("X-Tenant-Id", "100")
            .cookie(new org.springframework.http.HttpCookie("alop_session", "tok-cookie"),
                new org.springframework.http.HttpCookie("alop_csrf", "csrf-123"))
            .header("X-CSRF-Token", "csrf-123")
            .build());
    filter.filter(okCsrf, chain).block();
    assertEquals(HttpStatus.OK, okCsrf.getResponse().getStatusCode());
  }
}
