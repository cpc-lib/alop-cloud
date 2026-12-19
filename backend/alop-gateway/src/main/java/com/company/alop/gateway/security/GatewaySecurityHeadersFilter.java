package com.company.alop.gateway.security;

import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Applies hardened HTTP security response headers (CSP, X-Content-Type-Options,
 * X-Frame-Options, Referrer-Policy, Permissions-Policy) across all Gateway responses,
 * including early 401/403/429 rejections.
 */
public final class GatewaySecurityHeadersFilter implements GlobalFilter, Ordered {

  static final String DEFAULT_CSP = "default-src 'none'; frame-ancestors 'none'";

  private final String contentSecurityPolicy;

  public GatewaySecurityHeadersFilter() {
    this(DEFAULT_CSP);
  }

  public GatewaySecurityHeadersFilter(String contentSecurityPolicy) {
    this.contentSecurityPolicy =
        (contentSecurityPolicy == null || contentSecurityPolicy.isBlank())
            ? DEFAULT_CSP
            : contentSecurityPolicy.trim();
  }

  @Override
  public int getOrder() {
    return Ordered.HIGHEST_PRECEDENCE - 2;
  }

  @Override
  public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
    exchange.getResponse().beforeCommit(() -> {
      HttpHeaders headers = exchange.getResponse().getHeaders();
      putIfAbsent(headers, "X-Content-Type-Options", "nosniff");
      putIfAbsent(headers, "X-Frame-Options", "DENY");
      putIfAbsent(headers, "Referrer-Policy", "no-referrer");
      putIfAbsent(headers, "Permissions-Policy", "camera=(), microphone=(), geolocation=()");
      putIfAbsent(headers, "Content-Security-Policy", contentSecurityPolicy);
      return Mono.empty();
    });
    return chain.filter(exchange);
  }

  private static void putIfAbsent(HttpHeaders headers, String name, String value) {
    if (!headers.containsKey(name)) {
      headers.set(name, value);
    }
  }
}
