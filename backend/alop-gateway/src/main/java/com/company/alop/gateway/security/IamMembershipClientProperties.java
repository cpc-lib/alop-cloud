package com.company.alop.gateway.security;

import java.net.URI;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Required fail-fast configuration for Gateway-to-IAM mTLS membership verification. */
@ConfigurationProperties(prefix = "alop.security.iam")
public final class IamMembershipClientProperties {
    private static final Duration MIN_VERIFY_TIMEOUT = Duration.ofMillis(1);
    private static final Duration MAX_VERIFY_TIMEOUT = Duration.ofSeconds(5);
    private static final int MIN_IN_FLIGHT = 1;
    private static final int MAX_IN_FLIGHT = 1024;

    private URI baseUrl;
    private String sslBundle;
    private Duration verifyTimeout = Duration.ofMillis(500);
    private int maxInFlight = 128;
    private List<String> publicPaths = new ArrayList<>();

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

    public List<String> getPublicPaths() {
        return publicPaths;
    }

    public void setPublicPaths(List<String> publicPaths) {
        this.publicPaths = publicPaths == null ? new ArrayList<>() : new ArrayList<>(publicPaths);
    }

    public void validate() {
        if (baseUrl == null
                || !"https".equalsIgnoreCase(baseUrl.getScheme())
                || baseUrl.getHost() == null || baseUrl.getHost().isBlank()
                || baseUrl.getUserInfo() != null
                || baseUrl.getQuery() != null
                || baseUrl.getFragment() != null) {
            throw new IllegalStateException(
                    "alop.security.iam.base-url must be an https URI with host and no userInfo/query/fragment");
        }
        String path = baseUrl.getPath();
        if (path != null && !path.isEmpty() && !"/".equals(path)) {
            throw new IllegalStateException("alop.security.iam.base-url must not include a sub-path");
        }
        if (sslBundle == null || sslBundle.isBlank()) {
            throw new IllegalStateException("alop.security.iam.ssl-bundle is required");
        }
        String trimmedBundle = sslBundle.trim();
        if (trimmedBundle.startsWith("${") && trimmedBundle.endsWith("}")) {
            throw new IllegalStateException("alop.security.iam.ssl-bundle is unresolved");
        }
        if (verifyTimeout == null
                || verifyTimeout.compareTo(MIN_VERIFY_TIMEOUT) < 0
                || verifyTimeout.compareTo(MAX_VERIFY_TIMEOUT) > 0) {
            throw new IllegalStateException("alop.security.iam.verify-timeout must be between 1ms and 5s");
        }
        if (maxInFlight < MIN_IN_FLIGHT || maxInFlight > MAX_IN_FLIGHT) {
            throw new IllegalStateException("alop.security.iam.max-in-flight must be between 1 and 1024");
        }
    }
}
