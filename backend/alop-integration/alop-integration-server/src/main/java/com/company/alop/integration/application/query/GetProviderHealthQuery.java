package com.company.alop.integration.application.query;

/** Tenant-scoped query to check health snapshot of an external provider. */
public record GetProviderHealthQuery(long tenantId, String providerCode) {
}
