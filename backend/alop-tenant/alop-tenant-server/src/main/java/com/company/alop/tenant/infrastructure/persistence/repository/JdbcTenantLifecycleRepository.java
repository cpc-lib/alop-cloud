package com.company.alop.tenant.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.tenant.application.port.TenantLifecycleRepository;
import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * MyBatis-Plus + XML adapter for Tenant lifecycle persistence using lock-free snapshot reads and
 * conditional optimistic CAS writes (id + expected status + expected version).
 */
public final class JdbcTenantLifecycleRepository implements TenantLifecycleRepository {
    private final SqlSessionFactory sqlSessionFactory;

    public JdbcTenantLifecycleRepository(DataSource dataSource) {
        this(TenantMapperSupport.factoryFrom(dataSource));
    }

    public JdbcTenantLifecycleRepository(SqlSessionFactory sqlSessionFactory) {
        this.sqlSessionFactory =
                Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    }

    @Override
    public Optional<Tenant> findById(Connection connection, long tenantId) throws SQLException {
        Objects.requireNonNull(connection, "connection");
        if (tenantId <= 0) {
            throw new IllegalArgumentException("tenantId must be positive");
        }
        Map<String, Object> row = TenantMapperSupport.onConnection(
                connection, sqlSessionFactory, mapper -> mapper.findTenantById(tenantId));
        return row == null ? Optional.empty() : Optional.of(read(row));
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
        int updated = TenantMapperSupport.onConnection(connection, sqlSessionFactory,
                mapper -> mapper.compareAndUpdateTenantLifecycle(
                        tenant.id(), tenant.status().name(), expectedStatus.name(), expectedVersion, updatedBy));
        if (updated != 1) {
            throw new BusinessException(CommonErrors.OPTIMISTIC_LOCK_CONFLICT);
        }
    }

    private static Tenant read(Map<String, Object> row) throws SQLException {
        Object packageValue = TenantMapperSupport.col(row, "package_id");
        Long packageId = packageValue == null ? null : ((Number) packageValue).longValue();
        TenantStatus status;
        try {
            status = TenantStatus.valueOf((String) TenantMapperSupport.col(row, "status"));
        } catch (IllegalArgumentException invalid) {
            throw new SQLException("Unknown Tenant status", invalid);
        }
        return Tenant.rehydrate(
                ((Number) TenantMapperSupport.col(row, "id")).longValue(),
                (String) TenantMapperSupport.col(row, "tenant_create_request_id"),
                (String) TenantMapperSupport.col(row, "tenant_code"),
                (String) TenantMapperSupport.col(row, "tenant_name"),
                (String) TenantMapperSupport.col(row, "tenant_type"),
                packageId,
                (String) TenantMapperSupport.col(row, "timezone"),
                (String) TenantMapperSupport.col(row, "currency"),
                status,
                ((Number) TenantMapperSupport.col(row, "version")).longValue());
    }
}
