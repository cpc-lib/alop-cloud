package com.company.alop.tenant.domain.route;

import com.company.alop.tenant.domain.tenant.Tenant;
import java.util.Objects;
import java.util.Optional;

/** Fail-closed route resolution policy. */
public final class TenantRoutePolicy {
    private TenantRoutePolicy() {
    }

    public static Optional<TenantRouteResolution> resolve(Tenant tenant, TenantRoute route) {
        Objects.requireNonNull(tenant, "tenant");
        if (route == null) {
            return Optional.empty();
        }
        if (route.tenantId().value() != tenant.id()) {
            return Optional.empty();
        }
        if (!tenant.acceptsBusinessTraffic() || !route.isServable()) {
            return Optional.empty();
        }
        return Optional.of(new TenantRouteResolution(
                route.tenantId().value(),
                route.routeType(),
                route.datasourceKey(),
                route.schemaName(),
                route.region(),
                route.storageNamespace(),
                route.searchNamespace(),
                route.routeVersion()));
    }
}
