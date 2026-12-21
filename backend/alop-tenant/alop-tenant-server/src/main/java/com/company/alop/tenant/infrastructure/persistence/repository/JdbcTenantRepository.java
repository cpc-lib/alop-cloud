package com.company.alop.tenant.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.tenant.domain.repository.TenantRepository;
import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/** MyBatis-Plus + XML adapter for the Tenant schema; callers own the transaction. */
public final class JdbcTenantRepository implements TenantRepository {
    private final SqlSessionFactory sqlSessionFactory;

    public JdbcTenantRepository(DataSource dataSource) {
        this(TenantMapperSupport.factoryFrom(dataSource));
    }

    public JdbcTenantRepository(SqlSessionFactory sqlSessionFactory) {
        this.sqlSessionFactory =
                Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    }

    @Override
    public Optional<Tenant> findById(Connection connection, long tenantId) throws SQLException {
        requireConnection(connection);
        requireId(tenantId);
        Map<String, Object> row = TenantMapperSupport.onConnection(
                connection, sqlSessionFactory, mapper -> mapper.findTenantById(tenantId));
        return row == null ? Optional.empty() : Optional.of(read(row));
    }

    @Override
    public Optional<Tenant> findByIdForUpdate(Connection connection, long tenantId)
            throws SQLException {
        requireTransaction(connection);
        return findById(connection, tenantId);
    }

    @Override
    public void insert(Connection connection, Tenant tenant) throws SQLException {
        requireTransaction(connection);
        Objects.requireNonNull(tenant, "tenant");
        if (tenant.version() != 0) {
            throw new IllegalArgumentException("Only a new Tenant can be inserted");
        }
        TenantMapperSupport.onConnection(connection, sqlSessionFactory, mapper -> {
            mapper.insertTenant(tenant.id(), tenant.tenantCreateRequestId(), tenant.tenantCode(),
                    tenant.tenantName(), tenant.tenantType(), tenant.status().name(),
                    tenant.packageId(), tenant.timezone(), tenant.currency());
            return null;
        });
    }

    @Override
    public void updateLifecycle(Connection connection, Tenant tenant, long expectedVersion)
            throws SQLException {
        requireTransaction(connection);
        Objects.requireNonNull(tenant, "tenant");
        if (expectedVersion < 0 || tenant.version() != expectedVersion + 1) {
            throw new IllegalArgumentException("Tenant version does not match lifecycle transition");
        }
        int updated = TenantMapperSupport.onConnection(
                connection, sqlSessionFactory,
                mapper -> mapper.updateTenantLifecycle(tenant.id(), tenant.status().name(), expectedVersion));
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
        } catch (IllegalArgumentException ex) {
            throw new SQLException("Unknown Tenant status", ex);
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

    private static void requireConnection(Connection connection) {
        Objects.requireNonNull(connection, "connection");
    }

    private static void requireTransaction(Connection connection) throws SQLException {
        requireConnection(connection);
        if (connection.getAutoCommit()) {
            throw new IllegalStateException("Tenant lifecycle persistence requires an explicit transaction");
        }
    }

    private static void requireId(long tenantId) {
        if (tenantId <= 0) {
            throw new IllegalArgumentException("Tenant ID must be positive");
        }
    }
}
