package com.company.alop.tenant.application.service;

import com.company.alop.tenant.domain.tenant.TenantStatus;
import java.util.Objects;

/** Result returned by Tenant lifecycle state transitions. */
public record TenantLifecycleResult(long tenantId, TenantStatus status, long version) {
    public TenantLifecycleResult {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        Objects.requireNonNull(status, "status");
        if (version < 0) {
            throw new IllegalArgumentException("version must be non-negative");
        }
    }
}
