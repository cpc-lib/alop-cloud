package com.company.alop.tenant.infrastructure.persistence.repository;

import com.company.alop.tenant.application.provisioning.TenantBaselineConflictException;
import com.company.alop.tenant.application.provisioning.TenantProvisioningPolicy.Route;
import com.company.alop.tenant.domain.tenant.Tenant;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.function.LongSupplier;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/** Tenant-owned baseline initialization and deterministic failure tasks via MyBatis-Plus + XML. */
public final class JdbcTenantProvisioningRepository {
    private final SqlSessionFactory sqlSessionFactory;
    private final LongSupplier ids;

    public JdbcTenantProvisioningRepository(DataSource dataSource, LongSupplier ids) {
        this(TenantMapperSupport.factoryFrom(dataSource), ids);
    }

    public JdbcTenantProvisioningRepository(SqlSessionFactory sqlSessionFactory, LongSupplier ids) {
        this.sqlSessionFactory =
                Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
        this.ids = Objects.requireNonNull(ids, "ids");
    }

    /** Quota uses DDL defaults; only explicitly declared features and configured route are written idempotently. */
    public void initializeBaseline(Connection db, Tenant tenant, Route route, List<String> features)
            throws SQLException {
        transaction(db);
        Objects.requireNonNull(tenant, "tenant");
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(features, "features");

        if (!rowExists(db, tenant.id())) {
            try {
                long quotaId = ids.getAsLong();
                TenantMapperSupport.onConnection(db, sqlSessionFactory, mapper -> {
                    mapper.insertTenantQuota(quotaId, tenant.id());
                    return null;
                });
            } catch (SQLException collision) {
                if (collision.getErrorCode() != 1062 || !rowExists(db, tenant.id())) {
                    throw collision;
                }
            }
        }
        for (String feature : features) {
            Integer existingEnabled = findFeatureEnabled(db, tenant.id(), feature);
            if (existingEnabled == null) {
                try {
                    long featureId = ids.getAsLong();
                    TenantMapperSupport.onConnection(db, sqlSessionFactory, mapper -> {
                        mapper.insertTenantFeature(featureId, tenant.id(), feature);
                        return null;
                    });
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
            try {
                TenantMapperSupport.onConnection(db, sqlSessionFactory, mapper -> {
                    mapper.insertTenantRoute(tenant.id(), route.routeType(), route.datasourceKey(),
                            route.schemaName(), route.region(), route.storageNamespace(),
                            route.searchNamespace(), route.status());
                    return null;
                });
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

    private void enableFeature(Connection db, long tenantId, String feature) throws SQLException {
        TenantMapperSupport.onConnection(db, sqlSessionFactory, mapper -> {
            mapper.enableTenantFeature(tenantId, feature);
            return null;
        });
    }

    private boolean rowExists(Connection db, long tenantId) throws SQLException {
        Integer exists = TenantMapperSupport.onConnection(
                db, sqlSessionFactory, mapper -> mapper.findTenantQuotaExists(tenantId));
        return exists != null;
    }

    private Integer findFeatureEnabled(Connection db, long tenantId, String featureKey)
            throws SQLException {
        return TenantMapperSupport.onConnection(
                db, sqlSessionFactory, mapper -> mapper.findTenantFeatureEnabled(tenantId, featureKey));
    }

    private Route findRoute(Connection db, long tenantId) throws SQLException {
        Map<String, Object> row = TenantMapperSupport.onConnection(
                db, sqlSessionFactory, mapper -> mapper.findTenantRoute(tenantId));
        if (row == null) {
            return null;
        }
        return new Route(
                (String) TenantMapperSupport.col(row, "route_type"),
                (String) TenantMapperSupport.col(row, "datasource_key"),
                (String) TenantMapperSupport.col(row, "schema_name"),
                (String) TenantMapperSupport.col(row, "region"),
                (String) TenantMapperSupport.col(row, "storage_namespace"),
                (String) TenantMapperSupport.col(row, "search_namespace"),
                (String) TenantMapperSupport.col(row, "status"));
    }

    public Optional<String> packageCapability(Connection db, long packageId) throws SQLException {
        transaction(db);
        if (packageId <= 0) {
            throw new IllegalArgumentException("Package ID must be positive");
        }
        String capability = TenantMapperSupport.onConnection(
                db, sqlSessionFactory, mapper -> mapper.findTenantPackageCapability(packageId));
        return Optional.ofNullable(capability);
    }

    public void recordFailure(Connection db, long tenantId, String eventId, String traceId,
            String errorCode) throws SQLException {
        transaction(db);
        if (tenantId <= 0 || eventId == null || eventId.isBlank() || eventId.length() > 64
                || errorCode == null || errorCode.isBlank() || errorCode.length() > 128) {
            throw new IllegalArgumentException("Invalid failure task identity");
        }
        long taskId = ids.getAsLong();
        String safeTraceId = traceId != null && traceId.length() <= 128 ? traceId : null;
        TenantMapperSupport.onConnection(db, sqlSessionFactory, mapper -> {
            mapper.insertProvisioningFailureTask(taskId, tenantId, eventId, safeTraceId, errorCode);
            return null;
        });
    }

    private static void transaction(Connection db) throws SQLException {
        Objects.requireNonNull(db, "db");
        if (db.getAutoCommit()) {
            throw new IllegalStateException("Tenant provisioning requires an explicit transaction");
        }
    }
}
