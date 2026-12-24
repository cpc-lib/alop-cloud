package com.company.alop.tenant.application.query;

/** Query matching SPEC {@code GetTenantUsage}. */
public record GetTenantUsageQuery(long actorTenantId, long targetTenantId) {
    public GetTenantUsageQuery {
        if (targetTenantId <= 0) {
            throw new IllegalArgumentException("targetTenantId must be positive");
        }
    }
}
