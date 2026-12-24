package com.company.alop.integration.application.query;

import com.company.alop.integration.api.enums.ProviderStatus;

/** Tenant-scoped query to list registered external providers. */
public record ListProvidersQuery(long tenantId, ProviderStatus statusFilter) {
}
