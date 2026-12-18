package com.company.alop.framework.security;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Fail-fast security properties for downstream RS256 JWT + X-Tenant-Id verification.
 */
@ConfigurationProperties(prefix = "alop.security.downstream")
public class DownstreamJwtSecurityProperties {

  private static final Duration MIN_TIMEOUT = Duration.ofMillis(100);
  private static final Duration MAX_TIMEOUT = Duration.ofSeconds(10);

  private boolean enabled = true;
  private String jwkSetUri;
  private String issuer;
  private String audience;
  private String sslBundle;
  private Duration jwkTimeout = Duration.ofSeconds(3);
  private String protectedPathPrefix = "/api/admin/";
  private List<String> publicPaths = new ArrayList<>();

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public String getJwkSetUri() {
    return jwkSetUri;
  }

  public void setJwkSetUri(String jwkSetUri) {
    this.jwkSetUri = jwkSetUri;
  }

  public String getIssuer() {
    return issuer;
  }

  public void setIssuer(String issuer) {
    this.issuer = issuer;
  }

  public String getAudience() {
    return audience;
  }

  public void setAudience(String audience) {
    this.audience = audience;
  }

  public String getSslBundle() {
    return sslBundle;
  }

  public void setSslBundle(String sslBundle) {
    this.sslBundle = sslBundle;
  }

  public Duration getJwkTimeout() {
    return jwkTimeout;
  }

  public void setJwkTimeout(Duration jwkTimeout) {
    this.jwkTimeout = jwkTimeout;
  }

  public String getProtectedPathPrefix() {
    return protectedPathPrefix;
  }

  public void setProtectedPathPrefix(String protectedPathPrefix) {
    this.protectedPathPrefix = protectedPathPrefix;
  }

  public List<String> getPublicPaths() {
    return publicPaths;
  }

  public void setPublicPaths(List<String> publicPaths) {
    this.publicPaths = publicPaths != null ? new ArrayList<>(publicPaths) : new ArrayList<>();
  }

  public void validate() {
    requireResolved("alop.security.downstream.jwk-set-uri", jwkSetUri);
    requireResolved("alop.security.downstream.issuer", issuer);
    requireResolved("alop.security.downstream.audience", audience);
    URI uri = URI.create(jwkSetUri.trim());
    if (!"https".equalsIgnoreCase(uri.getScheme())
        || uri.getHost() == null || uri.getHost().isBlank()
        || uri.getUserInfo() != null
        || uri.getRawFragment() != null) {
      throw new IllegalArgumentException(
          "alop.security.downstream.jwk-set-uri must be an https URI with host and no userInfo/fragment");
    }
    if (jwkTimeout == null || jwkTimeout.compareTo(MIN_TIMEOUT) < 0 || jwkTimeout.compareTo(MAX_TIMEOUT) > 0) {
      throw new IllegalArgumentException(
          "alop.security.downstream.jwk-timeout must be between 100ms and 10s");
    }
    if (sslBundle != null && sslBundle.contains("${")) {
      throw new IllegalArgumentException("alop.security.downstream.ssl-bundle is unresolved");
    }
    if (protectedPathPrefix == null || !protectedPathPrefix.startsWith("/") || protectedPathPrefix.contains("*")) {
      throw new IllegalArgumentException(
          "alop.security.downstream.protected-path-prefix must start with '/' and contain no wildcards");
    }
    for (String path : publicPaths) {
      validateExactPath(path);
    }
  }

  public static void validateExactPath(String path) {
    if (path == null || path.isBlank() || !path.startsWith("/")) {
      throw new IllegalArgumentException("Public path must start with '/': " + path);
    }
    if (path.contains("*") || path.contains("?") || path.contains("#") || path.contains("%") || path.contains("\\")) {
      throw new IllegalArgumentException("Public path must be an exact canonical path without wildcards/encoding: " + path);
    }
    if (path.contains("//") || path.equals("/.") || path.equals("/..")
        || path.contains("/./") || path.contains("/../")
        || path.endsWith("/.") || path.endsWith("/..")) {
      throw new IllegalArgumentException("Public path must not contain relative or duplicate segments: " + path);
    }
  }

  private static void requireResolved(String name, String value) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(name + " is required");
    }
    if (value.contains("${")) {
      throw new IllegalArgumentException(name + " is unresolved");
    }
  }
}
