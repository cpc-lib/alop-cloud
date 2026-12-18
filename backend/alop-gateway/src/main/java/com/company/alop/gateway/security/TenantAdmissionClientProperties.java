package com.company.alop.gateway.security;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Required fail-fast configuration for Gateway-to-Tenant mTLS live admission verification. */
@ConfigurationProperties(prefix = "alop.security.tenant")
public final class TenantAdmissionClientProperties {
    private static final Duration MIN_VERIFY_TIMEOUT = Duration.ofMillis(1);
    private static final Duration MAX_VERIFY_TIMEOUT = Duration.ofSeconds(5);
    private static final int MIN_IN_FLIGHT = 1;
    private static final int MAX_IN_FLIGHT = 1024;

    private URI baseUrl;
    private String sslBundle;
    private Duration verifyTimeout = Duration.ofMillis(500);
    private int maxInFlight = 128;
    private List<String> bypassPaths = new ArrayList<>();

    public URI getBaseUrl() {
        return baseUrl;
    }

    public void setBaseUrl(URI baseUrl) {
        this.baseUrl = baseUrl;
    }

    public String getSslBundle() {
        return sslBundle;
    }

    public void setSslBundle(String sslBundle) {
        this.sslBundle = sslBundle;
    }

    public Duration getVerifyTimeout() {
        return verifyTimeout;
    }

    public void setVerifyTimeout(Duration verifyTimeout) {
        this.verifyTimeout = verifyTimeout;
    }

    public int getMaxInFlight() {
        return maxInFlight;
    }

    public void setMaxInFlight(int maxInFlight) {
        this.maxInFlight = maxInFlight;
    }

    public List<String> getBypassPaths() {
        return bypassPaths;
    }

    public void setBypassPaths(List<String> bypassPaths) {
        this.bypassPaths = bypassPaths == null ? new ArrayList<>() : new ArrayList<>(bypassPaths);
    }

    public void validate() {
        if (baseUrl == null
                || !"https".equalsIgnoreCase(baseUrl.getScheme())
                || baseUrl.getHost() == null || baseUrl.getHost().isBlank()
                || baseUrl.getUserInfo() != null
                || baseUrl.getQuery() != null
                || baseUrl.getFragment() != null
                || baseUrl.toString().contains("${")) {
            throw new IllegalStateException(
                    "alop.security.tenant.base-url must be an https URI with host and no userInfo/query/fragment");
        }
        int port = baseUrl.getPort();
        if (port != -1 && (port < 1 || port > 65535)) {
            throw new IllegalStateException("alop.security.tenant.base-url port must be between 1 and 65535");
        }
        String rawPath = baseUrl.getRawPath();
        if (rawPath != null && !rawPath.isEmpty() && !"/".equals(rawPath)) {
            throw new IllegalStateException("alop.security.tenant.base-url must not include a sub-path");
        }
        if (sslBundle == null || sslBundle.isBlank()) {
            throw new IllegalStateException("alop.security.tenant.ssl-bundle is required");
        }
        String trimmedBundle = sslBundle.trim();
        if (trimmedBundle.contains("${")) {
            throw new IllegalStateException("alop.security.tenant.ssl-bundle is unresolved");
        }
        if (verifyTimeout == null
                || verifyTimeout.compareTo(MIN_VERIFY_TIMEOUT) < 0
                || verifyTimeout.compareTo(MAX_VERIFY_TIMEOUT) > 0) {
            throw new IllegalStateException("alop.security.tenant.verify-timeout must be between 1ms and 5s");
        }
        if (maxInFlight < MIN_IN_FLIGHT || maxInFlight > MAX_IN_FLIGHT) {
            throw new IllegalStateException("alop.security.tenant.max-in-flight must be between 1 and 1024");
        }
    }
}
