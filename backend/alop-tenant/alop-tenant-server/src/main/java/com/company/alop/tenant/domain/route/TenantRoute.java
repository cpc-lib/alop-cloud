package com.company.alop.tenant.domain.route;

import com.company.alop.tenant.api.enums.TenantRouteStatus;
import com.company.alop.tenant.api.enums.TenantRouteType;
import com.company.alop.tenant.domain.model.TenantId;
import java.util.Objects;

/** Aggregate root representing {@code tenant_route} with fail-closed state transitions. */
public final class TenantRoute {
    private final TenantId tenantId;
    private TenantRouteType routeType;
    private String datasourceKey;
    private String schemaName;
    private String region;
    private String storageNamespace;
    private String searchNamespace;
    private TenantRouteStatus status;
    private long routeVersion;

    public TenantRoute(TenantId tenantId, TenantRouteType routeType, String datasourceKey,
            String schemaName, String region, String storageNamespace, String searchNamespace,
            TenantRouteStatus status, long routeVersion) {
        this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
        this.routeType = Objects.requireNonNull(routeType, "routeType");
        this.datasourceKey = requireNonBlank(datasourceKey, "datasourceKey", 128);
        this.schemaName = optionalBounded(schemaName, "schemaName", 128);
        this.region = optionalBounded(region, "region", 64);
        this.storageNamespace = optionalBounded(storageNamespace, "storageNamespace", 128);
        this.searchNamespace = optionalBounded(searchNamespace, "searchNamespace", 128);
        this.status = Objects.requireNonNull(status, "status");
        if (routeVersion < 0) {
            throw new IllegalArgumentException("routeVersion must be non-negative");
        }
        this.routeVersion = routeVersion;
    }

    public void switchRoute(TenantRouteType newRouteType, String newDatasourceKey,
            String newSchemaName, String newRegion, String newStorageNamespace,
            String newSearchNamespace) {
        if (status == TenantRouteStatus.DISABLED) {
            throw new IllegalStateException("Cannot switch a DISABLED tenant route");
        }
        Objects.requireNonNull(newRouteType, "newRouteType");
        String validatedDs = requireNonBlank(newDatasourceKey, "newDatasourceKey", 128);
        this.routeType = newRouteType;
        this.datasourceKey = validatedDs;
        this.schemaName = optionalBounded(newSchemaName, "newSchemaName", 128);
        this.region = optionalBounded(newRegion, "newRegion", 64);
        this.storageNamespace = optionalBounded(newStorageNamespace, "newStorageNamespace", 128);
        this.searchNamespace = optionalBounded(newSearchNamespace, "newSearchNamespace", 128);
        this.status = TenantRouteStatus.ACTIVE;
        this.routeVersion++;
    }

    public void beginDrain() {
        if (status != TenantRouteStatus.ACTIVE) {
            throw new IllegalStateException("Only ACTIVE route can enter DRAINING");
        }
        this.status = TenantRouteStatus.DRAINING;
        this.routeVersion++;
    }

    public void beginMigration() {
        if (status != TenantRouteStatus.DRAINING && status != TenantRouteStatus.ACTIVE) {
            throw new IllegalStateException("Route must be ACTIVE or DRAINING to begin migration");
        }
        this.status = TenantRouteStatus.MIGRATING;
        this.routeVersion++;
    }

    public void activate() {
        if (status == TenantRouteStatus.DISABLED) {
            throw new IllegalStateException("DISABLED route cannot be re-activated directly");
        }
        this.status = TenantRouteStatus.ACTIVE;
        this.routeVersion++;
    }

    public void disable() {
        this.status = TenantRouteStatus.DISABLED;
        this.routeVersion++;
    }

    public boolean isServable() {
        return status.isServable() && datasourceKey != null && !datasourceKey.isBlank();
    }

    public TenantId tenantId() { return tenantId; }
    public TenantRouteType routeType() { return routeType; }
    public String datasourceKey() { return datasourceKey; }
    public String schemaName() { return schemaName; }
    public String region() { return region; }
    public String storageNamespace() { return storageNamespace; }
    public String searchNamespace() { return searchNamespace; }
    public TenantRouteStatus status() { return status; }
    public long routeVersion() { return routeVersion; }

    private static String requireNonBlank(String value, String label, int max) {
        if (value == null || value.isBlank() || value.trim().length() > max) {
            throw new IllegalArgumentException(label + " must be 1-" + max + " characters");
        }
        return value.trim();
    }

    private static String optionalBounded(String value, String label, int max) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String trimmed = value.trim();
        if (trimmed.length() > max) {
            throw new IllegalArgumentException(label + " must be at most " + max + " characters");
        }
        return trimmed;
    }
}
