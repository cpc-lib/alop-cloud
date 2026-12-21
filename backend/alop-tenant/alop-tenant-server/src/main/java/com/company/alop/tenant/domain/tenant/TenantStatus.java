package com.company.alop.tenant.domain.tenant;

/** Frozen Tenant lifecycle states. */
public enum TenantStatus {
    CREATING,
    ACTIVE,
    SUSPENDED,
    EXPIRED,
    TERMINATING,
    TERMINATED
}
