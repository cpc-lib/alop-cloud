package com.company.alop.integration.domain.service;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.integration.domain.credentialmetadata.CredentialMetadata;
import com.company.alop.integration.domain.model.IntegrationErrorCodes;
import com.company.alop.integration.domain.policy.WebhookSignaturePolicy;
import com.company.alop.integration.domain.provider.ExternalProvider;
import com.company.alop.integration.domain.specification.TenantOwnershipSpecification;
import com.company.alop.integration.domain.webhook.WebhookEndpoint;
import java.time.Instant;
import java.util.Objects;
import java.util.function.Function;

/**
 * Pure domain service coordinating cross-aggregate invariants across provider, credential metadata,
 * and inbound webhook verification.
 */
public class IntegrationDomainService {

    /** Activates a provider only if its referenced credential belongs to the same tenant and is usable. */
    public void activateProvider(ExternalProvider provider, CredentialMetadata credential, Instant now) {
        Objects.requireNonNull(provider, "provider");
        Objects.requireNonNull(credential, "credential");
        Objects.requireNonNull(now, "now");
        TenantOwnershipSpecification.requireSameTenant(provider.tenantId(), credential.tenantId());
        if (provider.credentialMetadataId() != credential.id() || !credential.isUsable(now)) {
            throw new BusinessException(IntegrationErrorCodes.PROVIDER_CREDENTIAL_INVALID);
        }
        provider.activate(now);
    }

    /**
     * Verifies an inbound webhook payload against the endpoint's resolved HMAC-SHA256 secret.
     * Fails closed if endpoint is disabled, tenant mismatches, secret is missing/blank, or signature fails.
     */
    public void verifyWebhookRequest(
            long tenantId,
            WebhookEndpoint endpoint,
            byte[] rawPayload,
            String signatureHeader,
            Function<String, String> secretReferenceResolver) {
        Objects.requireNonNull(endpoint, "endpoint");
        Objects.requireNonNull(secretReferenceResolver, "secretReferenceResolver");
        TenantOwnershipSpecification.requireSameTenant(tenantId, endpoint.tenantId());
        if (!endpoint.enabled()) {
            throw new BusinessException(IntegrationErrorCodes.WEBHOOK_DISABLED);
        }
        String resolvedSecret = secretReferenceResolver.apply(endpoint.signingSecretReference());
        WebhookSignaturePolicy.verifyOrThrow(rawPayload, resolvedSecret, signatureHeader);
    }
}
