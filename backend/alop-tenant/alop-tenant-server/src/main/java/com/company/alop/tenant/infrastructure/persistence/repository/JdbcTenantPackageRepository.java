package com.company.alop.tenant.infrastructure.persistence.repository;

import com.company.alop.tenant.domain.repository.TenantPackageRepository;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/** MyBatis-Plus + XML adapter for the tenant_package catalog; callers own the transaction. */
public final class JdbcTenantPackageRepository implements TenantPackageRepository {
    private final SqlSessionFactory sqlSessionFactory;

    public JdbcTenantPackageRepository(DataSource dataSource) {
        this(TenantMapperSupport.factoryFrom(dataSource));
    }

    public JdbcTenantPackageRepository(SqlSessionFactory sqlSessionFactory) {
        this.sqlSessionFactory =
                Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    }

    @Override
    public Optional<Long> findActiveIdByCode(Connection connection, String packageCode)
            throws SQLException {
        Objects.requireNonNull(connection, "connection");
        if (packageCode == null || packageCode.isBlank() || packageCode.length() > 64) {
            throw new IllegalArgumentException("Package code is required");
        }
        Long id = TenantMapperSupport.onConnection(
                connection, sqlSessionFactory, mapper -> mapper.findActiveTenantPackageIdByCode(packageCode));
        return Optional.ofNullable(id);
    }
}
