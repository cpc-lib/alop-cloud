package com.company.alop.tenant.domain.provisioning;

/** Ordered baseline steps executed when provisioning a newly created tenant. */
public enum TenantProvisioningStep {
    QUOTA_INIT,
    FEATURE_INIT,
    ROUTE_INIT,
    BRANDING_INIT,
    ACTIVATE_TENANT
}
