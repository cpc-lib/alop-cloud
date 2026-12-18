package com.company.alop.tenant.infrastructure.security;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Strict HTTPS/mTLS transport settings for calling IAM platform authorization. */
@ConfigurationProperties(prefix = "alop.security.iam.platform")
public final class IamPlatformAuthorizationClientProperties {
    private static final Duration MIN_TIMEOUT = Duration.ofMillis(1);
    private static final Duration MAX_TIMEOUT = Duration.ofSeconds(5);

    private URI baseUrl;
    private String sslBundle;
    private Duration timeout = Duration.ofMillis(500);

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

    public Duration getTimeout() {
        return timeout;
    }

    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    public void validate() {
        if (baseUrl == null || !"https".equalsIgnoreCase(baseUrl.getScheme())
                || baseUrl.getHost() == null || baseUrl.getHost().isBlank()) {
            throw new IllegalStateException("alop.security.iam.platform.base-url must be a valid https URI");
        }
        if (sslBundle == null || sslBundle.isBlank()) {
            throw new IllegalStateException("alop.security.iam.platform.ssl-bundle is required");
        }
        if (timeout == null || timeout.compareTo(MIN_TIMEOUT) < 0 || timeout.compareTo(MAX_TIMEOUT) > 0) {
            throw new IllegalStateException("alop.security.iam.platform.timeout must be between 1ms and 5s");
        }
    }
}
