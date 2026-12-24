package com.company.alop.tenant.api.enums;

/** Public API representation of frozen Tenant lifecycle states. */
public enum TenantLifecycleStatus {
    CREATING,
    ACTIVE,
    SUSPENDED,
    EXPIRED,
    TERMINATING,
    TERMINATED;

    public boolean acceptsBusinessTraffic() {
        return this == ACTIVE;
    }

    public boolean isTerminal() {
        return this == TERMINATED;
    }
}
