package com.company.alop.integration.domain.webhook;

import com.company.alop.integration.domain.policy.CredentialReferencePolicy;
import java.time.Instant;
import java.util.Objects;

/**
 * Aggregate root representing a tenant-scoped inbound webhook endpoint.
 * Signing secret is stored solely as a validated reference via {@link CredentialReferencePolicy}.
 */
public final class WebhookEndpoint {

    private final long id;
    private final long tenantId;
    private final String providerCode;
    private final String callbackPath;
    private String signingSecretReference;
    private boolean enabled;
    private int version;
    private Instant updatedAt;

    public WebhookEndpoint(
            long id,
            long tenantId,
            String providerCode,
            String callbackPath,
            String signingSecretReference,
            boolean enabled,
            int version,
            Instant updatedAt) {
        if (id <= 0 || tenantId <= 0) {
            throw new IllegalArgumentException("id and tenantId must be positive");
        }
        if (providerCode == null || providerCode.isBlank()) {
            throw new IllegalArgumentException("providerCode must not be blank");
        }
        if (callbackPath == null || callbackPath.isBlank() || !callbackPath.startsWith("/")) {
            throw new IllegalArgumentException("callbackPath must start with '/'");
        }
        this.id = id;
        this.tenantId = tenantId;
        this.providerCode = providerCode.trim();
        this.callbackPath = callbackPath.trim();
        this.signingSecretReference = CredentialReferencePolicy.validate(signingSecretReference);
        this.enabled = enabled;
        this.version = Math.max(0, version);
        this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt");
    }

    public void disable(Instant now) {
        this.enabled = false;
        this.version += 1;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public void enable(Instant now) {
        this.enabled = true;
        this.version += 1;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public void rotateSigningSecretReference(String newReference, Instant now) {
        this.signingSecretReference = CredentialReferencePolicy.validate(newReference);
        this.version += 1;
        this.updatedAt = Objects.requireNonNull(now, "now");
    }

    public long id() { return id; }
    public long tenantId() { return tenantId; }
    public String providerCode() { return providerCode; }
    public String callbackPath() { return callbackPath; }
    public String signingSecretReference() { return signingSecretReference; }
    public boolean enabled() { return enabled; }
    public int version() { return version; }
    public Instant updatedAt() { return updatedAt; }
}
