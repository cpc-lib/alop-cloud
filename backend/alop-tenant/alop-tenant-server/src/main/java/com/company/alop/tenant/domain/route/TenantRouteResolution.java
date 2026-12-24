package com.company.alop.tenant.domain.route;

import com.company.alop.tenant.api.enums.TenantRouteType;
import java.util.Objects;

/** Immutable resolved routing target returned after fail-closed validation. */
public record TenantRouteResolution(
        long tenantId,
        TenantRouteType routeType,
        String datasourceKey,
        String schemaName,
        String region,
        String storageNamespace,
        String searchNamespace,
        long routeVersion) {

    public TenantRouteResolution {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        Objects.requireNonNull(routeType, "routeType");
        if (datasourceKey == null || datasourceKey.isBlank()) {
            throw new IllegalArgumentException("datasourceKey is required");
        }
        if (routeVersion < 0) {
            throw new IllegalArgumentException("routeVersion must be non-negative");
        }
    }
}
