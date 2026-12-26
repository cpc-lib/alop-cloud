package cc.ivera.alop.integration.application.query;

import cc.ivera.alop.integration.api.enums.ProviderStatus;

/** Tenant-scoped query to list registered external providers. */
public record ListProvidersQuery(long tenantId, ProviderStatus statusFilter) {
}
