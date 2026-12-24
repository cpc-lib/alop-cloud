package com.company.alop.tenant.domain.policy;

import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import java.util.Objects;
import java.util.Set;

/**
 * Enforces V7.0 admission invariant:
 * business tenant APIs require ACTIVE except explicitly allowed callback/settlement paths.
 */
public final class TenantAdmissionPolicy {
    private static final Set<String> DEFAULT_BYPASS_PATHS = Set.of(
            "/api/callback/payment",
            "/api/callback/notification",
            "/internal/settlement/reconcile");

    private final Set<String> allowedCallbackPaths;

    public TenantAdmissionPolicy() {
        this(DEFAULT_BYPASS_PATHS);
    }

    public TenantAdmissionPolicy(Set<String> allowedCallbackPaths) {
        this.allowedCallbackPaths = allowedCallbackPaths == null ? Set.of() : Set.copyOf(allowedCallbackPaths);
    }

    public boolean allowsAccess(Tenant tenant, String exactPath) {
        Objects.requireNonNull(tenant, "tenant");
        if (tenant.status() == TenantStatus.ACTIVE) {
            return true;
        }
        if (tenant.status() == TenantStatus.TERMINATED) {
            return false;
        }
        return exactPath != null && allowedCallbackPaths.contains(exactPath);
    }
}
