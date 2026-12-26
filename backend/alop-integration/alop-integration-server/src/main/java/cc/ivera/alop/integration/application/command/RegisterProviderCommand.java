package cc.ivera.alop.integration.application.command;

import cc.ivera.alop.integration.api.enums.ProviderType;

/** Command to register a new external provider in DRAFT state. */
public record RegisterProviderCommand(
        long tenantId,
        long operatorId,
        String providerCode,
        String displayName,
        ProviderType providerType,
        String endpointUrl,
        long credentialMetadataId,
        String traceId) {
}
