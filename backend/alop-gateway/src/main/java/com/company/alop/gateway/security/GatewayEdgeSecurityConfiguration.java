package com.company.alop.gateway.security;

import java.time.Clock;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.ReactiveStringRedisTemplate;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.reactive.CorsWebFilter;
import org.springframework.web.cors.reactive.UrlBasedCorsConfigurationSource;

/**
 * Configures Gateway edge hardening: security response headers, bounded rate limiting for
 * auth/callback paths, and an explicit non-wildcard CORS allowlist.
 */
@Configuration(proxyBeanMethods = false)
public class GatewayEdgeSecurityConfiguration {

  @Bean
  GatewaySecurityHeadersFilter gatewaySecurityHeadersFilter(
      @Value("${alop.gateway.security.csp:}") String csp) {
    return new GatewaySecurityHeadersFilter(csp);
  }

  @Bean
  GatewayRateLimiter gatewayRateLimiter(
      @Value("${alop.gateway.security.rate-limit.store:memory}") String store,
      @Value("${alop.gateway.security.rate-limit.max-entries:10000}") int maxEntries,
      ObjectProvider<ReactiveStringRedisTemplate> redisTemplateProvider) {
    InMemoryGatewayRateLimiter fallback = new InMemoryGatewayRateLimiter(maxEntries);
    if ("redis".equalsIgnoreCase(store == null ? "" : store.trim())) {
      ReactiveStringRedisTemplate template = redisTemplateProvider.getIfAvailable();
      if (template != null) {
        return new RedisGatewayRateLimiter(template, fallback);
      }
    }
    return fallback;
  }

  @Bean
  GatewayRateLimitFilter gatewayRateLimitFilter(
      @Value("${alop.gateway.security.rate-limit.enabled:true}") boolean enabled,
      @Value("${alop.gateway.security.rate-limit.login-max-requests:20}") int loginMaxRequests,
      @Value("${alop.gateway.security.rate-limit.callback-max-requests:120}") int callbackMaxRequests,
      @Value("${alop.gateway.security.rate-limit.window-seconds:60}") long windowSeconds,
      @Value("${alop.gateway.security.rate-limit.trust-forwarded-for:false}") boolean trustForwardedFor,
      GatewayRateLimiter gatewayRateLimiter) {
    return new GatewayRateLimitFilter(
        enabled, loginMaxRequests, callbackMaxRequests, windowSeconds, trustForwardedFor,
        Clock.systemUTC(), gatewayRateLimiter);
  }

  @Bean
  CorsWebFilter gatewayCorsWebFilter(
      @Value("${alop.gateway.security.cors.allowed-origins:}") String allowedOriginsCsv) {
    UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
    List<String> origins = parseOrigins(allowedOriginsCsv);
    if (!origins.isEmpty()) {
      CorsConfiguration config = new CorsConfiguration();
      config.setAllowedOrigins(origins);
      config.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
      config.setAllowedHeaders(List.of(
          "Authorization", "Content-Type", "X-Tenant-Id", "X-Trace-Id", "X-Request-Id", "Idempotency-Key", "X-CSRF-Token"));
      config.setExposedHeaders(List.of("X-Trace-Id", "Retry-After"));
      config.setAllowCredentials(true);
      config.setMaxAge(600L);
      source.registerCorsConfiguration("/**", config);
    }
    return new CorsWebFilter(source);
  }

  static List<String> parseOrigins(String csv) {
    if (csv == null || csv.isBlank()) {
      return List.of();
    }
    List<String> origins = Arrays.stream(csv.split(","))
        .map(String::trim)
        .filter(s -> !s.isEmpty())
        .toList();
    for (String origin : origins) {
      if ("*".equals(origin) || origin.contains("*")) {
        throw new IllegalArgumentException("Wildcard CORS origins are forbidden: " + origin);
      }
    }
    return origins;
  }
}
