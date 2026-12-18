package com.company.alop.tenant.infrastructure.persistence.repository;

import com.company.alop.tenant.application.port.TenantAdmissionRepository;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;
import java.util.Optional;
import javax.sql.DataSource;

/**
 * Lock-free live JDBC query over Tenant-owned tenant table for Gateway admission.
 * Never caches positive decisions and never uses pessimistic read locks.
 */
public final class JdbcTenantAdmissionRepository implements TenantAdmissionRepository {
    private static final String SELECT_STATUS = "SELECT status FROM tenant WHERE id = ?";

    private final DataSource dataSource;

    public JdbcTenantAdmissionRepository(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public Optional<TenantStatus> findStatusById(long tenantId) throws SQLException {
        if (tenantId <= 0) {
            return Optional.empty();
        }
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(SELECT_STATUS)) {
            statement.setLong(1, tenantId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    return Optional.empty();
                }
                String rawStatus = result.getString("status");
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
    }
}
