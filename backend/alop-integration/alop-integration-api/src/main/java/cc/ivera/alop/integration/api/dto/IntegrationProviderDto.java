package cc.ivera.alop.integration.api.dto;

import cc.ivera.alop.integration.api.enums.ProviderStatus;
import cc.ivera.alop.integration.api.enums.ProviderType;
import java.time.Instant;

/** Public DTO describing a registered external provider (references only, no plaintext secrets). */
public record IntegrationProviderDto(
        long id,
        long tenantId,
        String providerCode,
        String displayName,
        ProviderType providerType,
        String endpointUrl,
        long credentialMetadataId,
        ProviderStatus status,
        int version,
        Instant updatedAt) {
}
