package com.company.alop.infra.api.client;

import com.company.alop.infra.api.dto.ConfigEntryDto;
import com.company.alop.infra.api.dto.HealthProbeDto;
import com.company.alop.infra.api.dto.IntegrationTaskDto;
import com.company.alop.infra.api.dto.SecretRefDto;
import java.util.Optional;

/**
 * Pure Java cross-service contract for querying infrastructure metadata
 * (tenant configs, opaque secret references, integration tasks, and health probes).
 */
public interface InfraMetadataClient {

    Optional<ConfigEntryDto> findConfig(long tenantId, String configKey);

    Optional<SecretRefDto> findSecretRef(long tenantId, String secretKey);

    Optional<IntegrationTaskDto> findIntegrationTask(long tenantId, long taskId);

    HealthProbeDto getHealth();
}
