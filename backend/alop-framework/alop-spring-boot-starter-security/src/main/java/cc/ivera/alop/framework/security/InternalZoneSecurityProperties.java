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

  /**
   * Exact canonical paths that are authenticated (token/mTLS as configured) but do not carry a
   * single tenant header by design, e.g. platform-level authorize endpoints. Exemption never
   * relaxes credential checks.
   */
  private Set<String> tenantHeaderExemptPaths = new LinkedHashSet<>();

  /**
   * Canonical prefixes covering dynamic sub-paths, e.g. {@code /internal/tenant/v1/support-sessions/}
   * for {@code /internal/tenant/v1/support-sessions/{id}/revoke}. Prefixes must end with {@code /}
   * so they cannot match sibling paths sharing a string prefix.
   */
  private Set<String> tenantHeaderExemptPathPrefixes = new LinkedHashSet<>();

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

  public Set<String> getTenantHeaderExemptPaths() {
    return tenantHeaderExemptPaths;
  }

  public void setTenantHeaderExemptPaths(Set<String> tenantHeaderExemptPaths) {
    this.tenantHeaderExemptPaths = tenantHeaderExemptPaths != null
        ? new LinkedHashSet<>(tenantHeaderExemptPaths) : new LinkedHashSet<>();
  }

  public Set<String> getTenantHeaderExemptPathPrefixes() {
    return tenantHeaderExemptPathPrefixes;
  }

  public void setTenantHeaderExemptPathPrefixes(Set<String> tenantHeaderExemptPathPrefixes) {
    this.tenantHeaderExemptPathPrefixes = tenantHeaderExemptPathPrefixes != null
        ? new LinkedHashSet<>(tenantHeaderExemptPathPrefixes) : new LinkedHashSet<>();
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
    for (String exemptPath : tenantHeaderExemptPaths) {
      validateExemptEntry(exemptPath, false, pathPrefix);
    }
    for (String exemptPrefix : tenantHeaderExemptPathPrefixes) {
      validateExemptEntry(exemptPrefix, true, pathPrefix);
    }
  }

  private static void validateExemptEntry(String entry, boolean prefix, String pathPrefix) {
    if (entry == null || entry.isBlank()) {
      throw new IllegalArgumentException(
          "alop.security.internal tenant-header exemption entries must not be blank");
    }
    String value = entry.trim();
    if (!value.startsWith(pathPrefix) || value.contains("*") || value.contains("?")
        || value.contains("..") || value.contains("\\") || value.contains("%")
        || value.contains("//")) {
      throw new IllegalArgumentException(
          "tenant-header exemption must be a canonical path under " + pathPrefix);
    }
    if (prefix && !value.endsWith("/")) {
      throw new IllegalArgumentException(
          "tenant-header exempt path prefix must end with '/' to avoid sibling-prefix matches");
    }
  }
}
