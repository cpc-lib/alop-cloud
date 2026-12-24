package com.company.alop.tenant.api.enums;

/** Operational status of a tenant route entry. */
public enum TenantRouteStatus {
    ACTIVE,
    DRAINING,
    MIGRATING,
    DISABLED;

    public boolean isServable() {
        return this == ACTIVE;
    }
}
