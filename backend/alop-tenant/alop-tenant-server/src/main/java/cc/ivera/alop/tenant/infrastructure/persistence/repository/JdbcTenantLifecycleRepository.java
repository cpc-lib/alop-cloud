package cc.ivera.alop.tenant.infrastructure.persistence.repository;

import cc.ivera.alop.framework.common.error.BusinessException;
import cc.ivera.alop.framework.common.error.CommonErrors;
import cc.ivera.alop.tenant.application.port.TenantLifecycleRepository;
import cc.ivera.alop.tenant.domain.tenant.Tenant;
import cc.ivera.alop.tenant.domain.tenant.TenantStatus;
import cc.ivera.alop.tenant.infrastructure.persistence.entity.TenantRowEntity;
import java.sql.Connection;
import java.sql.SQLException;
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
        TenantRowEntity row = TenantMapperSupport.onConnection(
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

    private static Tenant read(TenantRowEntity row) throws SQLException {
        TenantStatus status;
        try {
            status = TenantStatus.valueOf(row.getStatus());
        } catch (IllegalArgumentException invalid) {
            throw new SQLException("Unknown Tenant status", invalid);
        }
        return Tenant.rehydrate(
                row.getId(),
                row.getTenantCreateRequestId(),
                row.getTenantCode(),
                row.getTenantName(),
                row.getTenantType(),
                row.getPackageId(),
                row.getTimezone(),
                row.getCurrency(),
                status,
                row.getVersion() == null ? 0L : row.getVersion());
    }
}
