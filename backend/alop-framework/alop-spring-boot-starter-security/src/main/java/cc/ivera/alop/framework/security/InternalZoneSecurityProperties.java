package cc.ivera.alop.framework.security;

import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Per-service opt-in hardening for the {@code /internal/**} service-to-service zone.
 *
 * <p>Disabled by default so services can be rolled forward one at a time. When enabled, at least
 * one credential mechanism must be configured; otherwise application startup fails fast instead of
 * exposing internal endpoints unauthenticated.
 */
@ConfigurationProperties(prefix = "alop.security.internal")
public class InternalZoneSecurityProperties {

  private static final int MIN_TOKEN_LENGTH = 32;
  private static final String PLACEHOLDER_MARKER = "CHANGE_ME";

  private boolean enabled = false;
  private String pathPrefix = "/internal/";
  private String token;
  private boolean requireMtls = false;
  private Set<String> allowedCallerIdentities = new LinkedHashSet<>();

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public String getPathPrefix() {
    return pathPrefix;
  }

  public void setPathPrefix(String pathPrefix) {
    this.pathPrefix = pathPrefix;
  }

  public String getToken() {
    return token;
  }

  public void setToken(String token) {
    this.token = token;
  }

  public boolean isRequireMtls() {
    return requireMtls;
  }

  public void setRequireMtls(boolean requireMtls) {
    this.requireMtls = requireMtls;
  }

  public Set<String> getAllowedCallerIdentities() {
    return allowedCallerIdentities;
  }

  public void setAllowedCallerIdentities(Set<String> allowedCallerIdentities) {
    this.allowedCallerIdentities = allowedCallerIdentities != null
        ? new LinkedHashSet<>(allowedCallerIdentities) : new LinkedHashSet<>();
  }

  public boolean hasToken() {
    return token != null && !token.isBlank();
  }

  /**
   * Validates the internal zone configuration.
   *
   * @throws IllegalArgumentException when enabled without a usable credential, or when the prefix
   *     or token shape is unsafe
   */
  public void validate() {
    if (pathPrefix == null || !pathPrefix.startsWith("/") || pathPrefix.contains("*")
        || pathPrefix.contains("..") || pathPrefix.contains("\\")) {
      throw new IllegalArgumentException(
          "alop.security.internal.path-prefix must start with '/' and contain no wildcards");
    }
    if (hasToken()) {
      String trimmed = token.trim();
      if (trimmed.contains(PLACEHOLDER_MARKER)) {
        throw new IllegalArgumentException(
            "alop.security.internal.token must not keep the CHANGE_ME placeholder");
      }
      if (trimmed.length() < MIN_TOKEN_LENGTH) {
        throw new IllegalArgumentException(
            "alop.security.internal.token must be at least " + MIN_TOKEN_LENGTH + " characters");
      }
    }
    if (requireMtls) {
      for (String identity : allowedCallerIdentities) {
        if (identity == null || identity.isBlank()) {
          throw new IllegalArgumentException(
              "alop.security.internal.allowed-caller-identities must not contain blank entries");
        }
      }
      if (allowedCallerIdentities.isEmpty()) {
        throw new IllegalArgumentException(
            "alop.security.internal.allowed-caller-identities is required when require-mtls=true");
      }
    }
    if (enabled && !hasToken() && !requireMtls) {
      throw new IllegalArgumentException(
          "alop.security.internal is enabled but neither token nor require-mtls is configured");
    }
  }
}
