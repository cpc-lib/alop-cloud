package com.company.alop.tenant.domain.tenant;

/** Result of the cross-module closure checks required before final termination. */
public final class TenantTerminationReadiness {
    private final boolean ready;

    private TenantTerminationReadiness(boolean ready) {
        this.ready = ready;
    }

    public static TenantTerminationReadiness ready() {
        return new TenantTerminationReadiness(true);
    }

    public static TenantTerminationReadiness blocked() {
        return new TenantTerminationReadiness(false);
    }

    public boolean isReady() {
        return ready;
    }
}
