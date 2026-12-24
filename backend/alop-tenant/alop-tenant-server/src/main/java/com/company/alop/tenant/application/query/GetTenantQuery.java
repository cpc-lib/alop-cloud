package com.company.alop.tenant.application.query;

/** Query matching SPEC {@code GetTenant}. */
public record GetTenantQuery(long actorTenantId, long targetTenantId) {
    public GetTenantQuery {
        if (targetTenantId <= 0) {
            throw new IllegalArgumentException("targetTenantId must be positive");
        }
    }
}
