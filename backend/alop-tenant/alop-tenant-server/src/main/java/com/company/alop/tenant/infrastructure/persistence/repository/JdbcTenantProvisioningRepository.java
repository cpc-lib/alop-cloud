package com.company.alop.tenant.infrastructure.persistence.repository;

import com.company.alop.tenant.application.provisioning.TenantBaselineConflictException;
import com.company.alop.tenant.application.provisioning.TenantProvisioningPolicy.Route;
import com.company.alop.tenant.domain.tenant.Tenant;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;

/** Tenant-owned baseline initialization and deterministic failure tasks. */
public final class JdbcTenantProvisioningRepository {
    private final LongSupplier ids;

    public JdbcTenantProvisioningRepository(LongSupplier ids) {
        this.ids = Objects.requireNonNull(ids, "ids");
    }

    /** Quota uses DDL defaults; only explicitly declared features and configured route are written idempotently. */
    public void initializeBaseline(Connection db, Tenant tenant, Route route, List<String> features)
            throws SQLException {
        transaction(db);
        Objects.requireNonNull(tenant, "tenant");
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(features, "features");

        if (!rowExists(db, "SELECT 1 FROM tenant_quota WHERE tenant_id=?", tenant.id())) {
            try (PreparedStatement statement = db.prepareStatement(
                    "INSERT INTO tenant_quota (id, tenant_id) VALUES (?, ?)")) {
                statement.setLong(1, ids.getAsLong());
                statement.setLong(2, tenant.id());
                statement.executeUpdate();
            } catch (SQLException collision) {
                if (collision.getErrorCode() != 1062
                        || !rowExists(db, "SELECT 1 FROM tenant_quota WHERE tenant_id=?", tenant.id())) {
                    throw collision;
                }
            }
        }
        for (String feature : features) {
            Integer existingEnabled = findFeatureEnabled(db, tenant.id(), feature);
            if (existingEnabled == null) {
                try (PreparedStatement statement = db.prepareStatement(
                        "INSERT INTO tenant_feature (id, tenant_id, feature_key, enabled) "
                                + "VALUES (?, ?, ?, 1)")) {
                    statement.setLong(1, ids.getAsLong());
                    statement.setLong(2, tenant.id());
                    statement.setString(3, feature);
                    statement.executeUpdate();
                } catch (SQLException collision) {
                    if (collision.getErrorCode() != 1062) {
                        throw collision;
                    }
                    enableFeature(db, tenant.id(), feature);
                }
            } else if (existingEnabled != 1) {
                enableFeature(db, tenant.id(), feature);
            }
        }
        Route existingRoute = findRoute(db, tenant.id());
        if (existingRoute == null) {
            try (PreparedStatement statement = db.prepareStatement("""
                    INSERT INTO tenant_route
                      (tenant_id, route_type, datasource_key, schema_name, region, storage_namespace,
                       search_namespace, status, route_version)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, 0)
                    """)) {
                statement.setLong(1, tenant.id());
                statement.setString(2, route.routeType());
                statement.setString(3, route.datasourceKey());
                statement.setString(4, route.schemaName());
                statement.setString(5, route.region());
                statement.setString(6, route.storageNamespace());
                statement.setString(7, route.searchNamespace());
                statement.setString(8, route.status());
                statement.executeUpdate();
            } catch (SQLException collision) {
                if (collision.getErrorCode() != 1062) {
                    throw collision;
                }
                Route concurrentRoute = findRoute(db, tenant.id());
                if (concurrentRoute == null) {
                    throw collision;
                }
                if (!concurrentRoute.equals(route)) {
                    throw new TenantBaselineConflictException("Pre-existing tenant_route conflicts with policy");
                }
            }
        } else if (!existingRoute.equals(route)) {
            throw new TenantBaselineConflictException("Pre-existing tenant_route conflicts with policy");
        }
    }

    private static void enableFeature(Connection db, long tenantId, String feature) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement(
                "UPDATE tenant_feature SET enabled=1 WHERE tenant_id=? AND feature_key=?")) {
            statement.setLong(1, tenantId);
            statement.setString(2, feature);
            statement.executeUpdate();
        }
    }

    private static boolean rowExists(Connection db, String sql, long tenantId) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement(sql)) {
            statement.setLong(1, tenantId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next();
            }
        }
    }

    private static Integer findFeatureEnabled(Connection db, long tenantId, String featureKey) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement(
                "SELECT enabled FROM tenant_feature WHERE tenant_id=? AND feature_key=?")) {
            statement.setLong(1, tenantId);
            statement.setString(2, featureKey);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? result.getInt(1) : null;
            }
        }
    }

    private static Route findRoute(Connection db, long tenantId) throws SQLException {
        try (PreparedStatement statement = db.prepareStatement("""
                SELECT route_type, datasource_key, schema_name, region, storage_namespace,
                       search_namespace, status
                  FROM tenant_route WHERE tenant_id=?
                """)) {
            statement.setLong(1, tenantId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return null;
                }
                return new Route(
                        result.getString("route_type"),
                        result.getString("datasource_key"),
                        result.getString("schema_name"),
                        result.getString("region"),
                        result.getString("storage_namespace"),
                        result.getString("search_namespace"),
                        result.getString("status"));
            }
        }
    }

    public Optional<String> packageCapability(Connection db, long packageId) throws SQLException {
        transaction(db);
        if (packageId <= 0) {
            throw new IllegalArgumentException("Package ID must be positive");
        }
        try (PreparedStatement statement = db.prepareStatement(
                "SELECT capability_json FROM tenant_package WHERE id=?")) {
            statement.setLong(1, packageId);
            try (ResultSet result = statement.executeQuery()) {
                return result.next() ? Optional.ofNullable(result.getString(1)) : Optional.empty();
            }
        }
    }

    public void recordFailure(Connection db, long tenantId, String eventId, String traceId,
            String errorCode) throws SQLException {
        transaction(db);
        if (tenantId <= 0 || eventId == null || eventId.isBlank() || eventId.length() > 64
                || errorCode == null || errorCode.isBlank() || errorCode.length() > 128) {
            throw new IllegalArgumentException("Invalid failure task identity");
        }
        try (PreparedStatement statement = db.prepareStatement("""
                INSERT INTO integration_task
                  (id, tenant_id, task_type, business_type, business_id, event_id, trace_id,
                   status, retry_count, last_error_code, last_error_message, manual_required,
                   created_at, updated_at)
                VALUES (?, ?, 'TENANT_PROVISIONING', 'TENANT', ?, ?, ?, 'OPEN', 0, ?,
                        'Tenant provisioning requires manual review', 1,
                        UTC_TIMESTAMP(3), UTC_TIMESTAMP(3))
                """)) {
            statement.setLong(1, ids.getAsLong());
            statement.setLong(2, tenantId);
            statement.setLong(3, tenantId);
            statement.setString(4, eventId);
            statement.setString(5, traceId != null && traceId.length() <= 128 ? traceId : null);
            statement.setString(6, errorCode);
            statement.executeUpdate();
        }
    }

    private static void transaction(Connection db) throws SQLException {
        Objects.requireNonNull(db, "db");
        if (db.getAutoCommit()) {
            throw new IllegalStateException("Tenant provisioning requires an explicit transaction");
        }
    }
}
