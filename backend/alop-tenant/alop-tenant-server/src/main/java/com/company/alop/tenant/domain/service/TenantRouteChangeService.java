package com.company.alop.tenant.domain.service;

import com.company.alop.tenant.api.enums.TenantRouteType;
import com.company.alop.tenant.domain.event.TenantRouteChangedEvent;
import com.company.alop.tenant.domain.route.TenantRoute;
import com.company.alop.tenant.domain.tenant.Tenant;
import java.time.Instant;
import java.util.Objects;

/** Pure domain service applying audited fail-closed route changes. */
public final class TenantRouteChangeService {
    public TenantRouteChangedEvent changeRoute(String eventId, Tenant tenant, TenantRoute route,
            TenantRouteType newRouteType, String newDatasourceKey, String newSchemaName,
            String newRegion, String newStorageNamespace, String newSearchNamespace,
            String reason, long operatorId, Instant occurredAt) {
        Objects.requireNonNull(tenant, "tenant");
        Objects.requireNonNull(route, "route");
        if (route.tenantId().value() != tenant.id()) {
            throw new IllegalArgumentException("Route does not belong to tenant " + tenant.id());
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("Audit reason is required for route changes");
        }
        if (operatorId <= 0) {
            throw new IllegalArgumentException("operatorId must be positive");
        }

        TenantRouteType previousType = route.routeType();
        String previousDs = route.datasourceKey();

        route.switchRoute(newRouteType, newDatasourceKey, newSchemaName,
                newRegion, newStorageNamespace, newSearchNamespace);

        return new TenantRouteChangedEvent(
                eventId,
                tenant.id(),
                previousType,
                previousDs,
                route.routeType(),
                route.datasourceKey(),
                route.schemaName(),
                route.region(),
                route.routeVersion(),
                reason.trim(),
                operatorId,
                occurredAt);
    }
}
