package com.company.alop.integration.api.client;

import com.company.alop.integration.api.dto.IntegrationHealthDto;
import com.company.alop.integration.api.dto.IntegrationProviderDto;
import com.company.alop.integration.api.dto.IntegrationTaskDto;
import java.util.List;
import java.util.Optional;

/** Cross-service contract for querying integration platform providers, health, and tasks. */
public interface IntegrationPlatformClient {

    Optional<IntegrationProviderDto> findProviderByCode(long tenantId, String providerCode);

    List<IntegrationProviderDto> listProviders(long tenantId);

    Optional<IntegrationHealthDto> getProviderHealth(long tenantId, String providerCode);

    List<IntegrationTaskDto> listTasks(long tenantId, String status);
}
