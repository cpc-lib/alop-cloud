package com.company.alop.iam.infrastructure.config;

import java.net.URI;
import org.springframework.boot.context.properties.ConfigurationProperties;

/** Required JWT verification properties for IAM internal authorization endpoints. */
@ConfigurationProperties(prefix = "alop.security.jwt")
public final class IamJwtProperties {
    private String jwkSetUri;
    private String issuer;
    private String audience;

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

    public void validate() {
        String uriText = requireText(jwkSetUri, "alop.security.jwt.jwk-set-uri");
        URI uri;
        try {
            uri = URI.create(uriText);
        } catch (IllegalArgumentException invalid) {
            throw new IllegalStateException("alop.security.jwt.jwk-set-uri must be a valid URI", invalid);
        }
        String scheme = uri.getScheme();
        if ((!"https".equalsIgnoreCase(scheme) && !"http".equalsIgnoreCase(scheme))
                || uri.getHost() == null || uri.getHost().isBlank()) {
            throw new IllegalStateException("alop.security.jwt.jwk-set-uri must be an http/https URI with host");
        }
        requireText(issuer, "alop.security.jwt.issuer");
        requireText(audience, "alop.security.jwt.audience");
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
