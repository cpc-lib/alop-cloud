package com.company.alop.integration.domain.repository;

import com.company.alop.integration.domain.webhook.WebhookEndpoint;
import java.util.List;
import java.util.Optional;

/** Tenant-scoped repository port for {@link WebhookEndpoint}. */
public interface WebhookEndpointRepository {

    Optional<WebhookEndpoint> findById(long tenantId, long id);

    Optional<WebhookEndpoint> findByPath(long tenantId, String callbackPath);

    List<WebhookEndpoint> findByProviderCode(long tenantId, String providerCode);

    void save(WebhookEndpoint endpoint);

    /** Optimistic CAS update; throws conflict error if expectedVersion does not match. */
    void updateWithVersion(WebhookEndpoint endpoint, int expectedVersion);
}
