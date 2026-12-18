package com.company.alop.iam.infrastructure.config;

import java.net.URI;
import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Required JWT verification properties for IAM internal authorization endpoints. */
@ConfigurationProperties(prefix = "alop.security.jwt")
public final class IamJwtProperties {
    private static final Duration MIN_JWK_TIMEOUT = Duration.ofMillis(100);
    private static final Duration MAX_JWK_TIMEOUT = Duration.ofSeconds(10);

    private String jwkSetUri;
    private String issuer;
    private String audience;
    private Duration jwkTimeout = Duration.ofSeconds(3);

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

    public Duration getJwkTimeout() {
        return jwkTimeout;
    }

    public void setJwkTimeout(Duration jwkTimeout) {
        this.jwkTimeout = jwkTimeout;
    }

    public void validate() {
        String uriText = requireText(jwkSetUri, "alop.security.jwt.jwk-set-uri");
        URI uri;
        try {
            uri = URI.create(uriText);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("alop.security.jwt.jwk-set-uri must be a valid URI", invalid);
        }
        if (!"https".equalsIgnoreCase(uri.getScheme())
                || uri.getHost() == null || uri.getHost().isBlank()
                || uri.getUserInfo() != null
                || uri.getFragment() != null) {
            throw new IllegalStateException(
                    "alop.security.jwt.jwk-set-uri must be an https URI with host and no userInfo/fragment");
        }
        requireText(issuer, "alop.security.jwt.issuer");
        requireText(audience, "alop.security.jwt.audience");
        if (jwkTimeout == null || jwkTimeout.compareTo(MIN_JWK_TIMEOUT) < 0
                || jwkTimeout.compareTo(MAX_JWK_TIMEOUT) > 0) {
            throw new IllegalStateException(
                    "alop.security.jwt.jwk-timeout must be between 100ms and 10s");
        }
    }

    private static String requireText(String value, String property) {
        if (value == null || value.isBlank()) {
            throw new IllegalStateException(property + " is required");
        }
        String trimmed = value.trim();
        if (trimmed.startsWith("${") && trimmed.endsWith("}")) {
            throw new IllegalStateException(property + " is unresolved");
        }
        return trimmed;
    }
}
