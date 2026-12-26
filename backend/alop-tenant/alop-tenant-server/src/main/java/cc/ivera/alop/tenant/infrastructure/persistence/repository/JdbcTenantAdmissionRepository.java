package cc.ivera.alop.tenant.infrastructure.persistence.repository;

import cc.ivera.alop.tenant.application.port.TenantAdmissionRepository;
import cc.ivera.alop.tenant.domain.tenant.TenantStatus;
import cc.ivera.alop.tenant.infrastructure.persistence.entity.TenantRowEntity;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Lock-free live MyBatis-Plus query over Tenant-owned tenant table for Gateway admission.
 * Never caches positive decisions and never uses pessimistic read locks.
 */
public final class JdbcTenantAdmissionRepository implements TenantAdmissionRepository {
    private final SqlSessionFactory sqlSessionFactory;

    public JdbcTenantAdmissionRepository(DataSource dataSource) {
        this(TenantMapperSupport.factoryFrom(dataSource));
    }

    public JdbcTenantAdmissionRepository(SqlSessionFactory sqlSessionFactory) {
        this.sqlSessionFactory =
                Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    }

    @Override
    public Optional<TenantStatus> findStatusById(long tenantId) throws SQLException {
        if (tenantId <= 0) {
            return Optional.empty();
        }
        TenantRowEntity row = TenantMapperSupport.inAutoCommitSession(
                sqlSessionFactory, mapper -> mapper.findTenantStatusRow(tenantId));
        if (row == null) {
            return Optional.empty();
        }
        String rawStatus = row.getStatus();
        if (rawStatus == null) {
            throw new SQLException("Tenant status is null");
        }
        try {
            return Optional.of(TenantStatus.valueOf(rawStatus));
        } catch (IllegalArgumentException invalid) {
            throw new SQLException("Unknown Tenant status", invalid);
        }
    }
}
