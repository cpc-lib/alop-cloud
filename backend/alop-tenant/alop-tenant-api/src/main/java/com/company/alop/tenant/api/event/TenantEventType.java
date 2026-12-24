package com.company.alop.tenant.api.event;

/** Canonical Tenant domain event names produced under ALOP V7.0. */
public enum TenantEventType {
    TENANT_CREATED("TenantCreated"),
    TENANT_SUSPENDED("TenantSuspended"),
    TENANT_RESUMED("TenantResumed"),
    TENANT_EXPIRED("TenantExpired"),
    TENANT_TERMINATION_REQUESTED("TenantTerminationRequested"),
    TENANT_TERMINATED("TenantTerminated"),
    TENANT_ROUTE_CHANGED("TenantRouteChanged"),
    TENANT_PACKAGE_CHANGED("TenantPackageChanged");

    private final String wireName;

    TenantEventType(String wireName) {
        this.wireName = wireName;
    }

    public String wireName() {
        return wireName;
    }
}
