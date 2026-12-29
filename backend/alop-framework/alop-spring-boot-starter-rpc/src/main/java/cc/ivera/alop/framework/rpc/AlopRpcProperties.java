package cc.ivera.alop.framework.rpc;

import java.util.LinkedHashSet;
import java.util.Set;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Configuration properties for ALOP Apache Dubbo 3 (Triple) RPC layer.
 *
 * <p>Disabled by default ({@code alop.rpc.enabled=false}) so isolated unit tests never open
 * network sockets or connect to Nacos unless explicitly opted in.
 */
@ConfigurationProperties(prefix = "alop.rpc")
public class AlopRpcProperties {

  public static final int MIN_TOKEN_LENGTH = 32;

  private boolean enabled = false;
  private Security security = new Security();

  public boolean isEnabled() {
    return enabled;
  }

  public void setEnabled(boolean enabled) {
    this.enabled = enabled;
  }

  public Security getSecurity() {
    return security;
  }

  public void setSecurity(Security security) {
    this.security = security == null ? new Security() : security;
  }

  public static class Security {
    private Boolean enabled;
    private String token = "";
    private Set<String> tenantHeaderExemptMethods = new LinkedHashSet<>();

    public Boolean getEnabled() {
      return enabled;
    }

    public void setEnabled(Boolean enabled) {
      this.enabled = enabled;
    }

    public String getToken() {
      return token;
    }

    public void setToken(String token) {
      this.token = token == null ? "" : token.trim();
    }

    public Set<String> getTenantHeaderExemptMethods() {
      return tenantHeaderExemptMethods;
    }

    public void setTenantHeaderExemptMethods(Set<String> tenantHeaderExemptMethods) {
      this.tenantHeaderExemptMethods = tenantHeaderExemptMethods == null
          ? new LinkedHashSet<>() : new LinkedHashSet<>(tenantHeaderExemptMethods);
    }

    public void validateIfEnabled(boolean effectiveEnabled, String effectiveToken) {
      if (!effectiveEnabled) {
        return;
      }
      if (effectiveToken == null || effectiveToken.isBlank()) {
        throw new IllegalArgumentException(
            "alop.rpc.security.enabled=true requires a >=32-char internal auth token");
      }
      String trimmed = effectiveToken.trim();
      if ("CHANGE_ME".equalsIgnoreCase(trimmed) || trimmed.contains("CHANGE_ME")) {
        throw new IllegalArgumentException("RPC internal auth token must not use CHANGE_ME placeholder");
      }
      if (trimmed.length() < MIN_TOKEN_LENGTH) {
        throw new IllegalArgumentException(
            "RPC internal auth token must be at least " + MIN_TOKEN_LENGTH + " characters");
      }
    }
  }
}
