package com.company.alop.tenant.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.tenant.application.port.TenantLifecycleRepository;
import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;

/**
 * JDBC adapter for Tenant lifecycle persistence using lock-free snapshot reads and
 * conditional optimistic CAS writes (id + expected status + expected version).
 */
public final class JdbcTenantLifecycleRepository implements TenantLifecycleRepository {
    private static final String SELECT_SNAPSHOT = """
            SELECT id, tenant_create_request_id, tenant_code, tenant_name, tenant_type, status,
                   package_id, timezone, currency, version
              FROM tenant
             WHERE id = ?
            """;

    private static final String CAS_UPDATE_LIFECYCLE = """
            UPDATE tenant
               SET status = ?, version = version + 1, updated_by = ?, updated_at = UTC_TIMESTAMP(3)
             WHERE id = ? AND status = ? AND version = ?
            """;

    @Override
    public Optional<Tenant> findById(Connection connection, long tenantId) throws SQLException {
        Objects.requireNonNull(connection, "connection");
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        try (PreparedStatement statement = connection.prepareStatement(SELECT_SNAPSHOT)) {
            statement.setLong(1, tenantId);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? Optional.of(read(rs)) : Optional.empty();
            }
        }
    }

    @Override
    public void compareAndUpdateLifecycle(Connection connection, Tenant tenant, TenantStatus expectedStatus,
            long expectedVersion, long updatedBy) throws SQLException {
        Objects.requireNonNull(connection, "connection");
        Objects.requireNonNull(tenant, "tenant");
        Objects.requireNonNull(expectedStatus, "expectedStatus");
        if (connection.getAutoCommit()) {
            throw new IllegalStateException("Optimistic CAS lifecycle write requires an explicit transaction");
        }
        if (expectedVersion < 0 || tenant.version() != expectedVersion + 1 || updatedBy <= 0) {
            throw new IllegalArgumentException("Invalid lifecycle version or actor metadata");
        }
        try (PreparedStatement statement = connection.prepareStatement(CAS_UPDATE_LIFECYCLE)) {
            statement.setString(1, tenant.status().name());
            statement.setLong(2, updatedBy);
            statement.setLong(3, tenant.id());
            statement.setString(4, expectedStatus.name());
            statement.setLong(5, expectedVersion);
            if (statement.executeUpdate() != 1) {
                throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
            }
        }
    }

    private static Tenant read(ResultSet rs) throws SQLException {
        Long packageId = rs.getObject("package_id", Long.class);
        TenantStatus status;
        try {
            status = TenantStatus.valueOf(rs.getString("status"));
        } catch (IllegalArgumentException invalid) {
            throw new SQLException("Unknown Tenant status", invalid);
        }
        return Tenant.rehydrate(
                rs.getLong("id"),
                rs.getString("tenant_create_request_id"),
                rs.getString("tenant_code"),
                rs.getString("tenant_name"),
                rs.getString("tenant_type"),
                packageId,
                rs.getString("timezone"),
                rs.getString("currency"),
                status,
                rs.getLong("version"));
    }
}
