package com.company.alop.iam.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.iam.application.service.MembershipAuthority;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;
import javax.sql.DataSource;

/**
 * Live JDBC authority over IAM-owned platform_user and tenant_user_membership tables.
 * Never reads Tenant-owned tables or caches positive decisions.
 */
public final class JdbcMembershipAuthority implements MembershipAuthority {
    private static final String SQL = """
            SELECT m.id, m.tenant_id, m.user_id
              FROM tenant_user_membership AS m
              JOIN platform_user AS u ON u.id = m.user_id AND u.status = 'ACTIVE'
             WHERE m.id = ? AND m.tenant_id = ? AND m.user_id = ? AND m.status = 'ACTIVE'
             LIMIT 1
            """;

    private final DataSource dataSource;

    public JdbcMembershipAuthority(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public TenantContext verify(long userId, long tenantId, long membershipId) throws SQLException {
        if (userId <= 0 || tenantId <= 0 || membershipId <= 0) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(SQL)) {
            statement.setLong(1, membershipId);
            statement.setLong(2, tenantId);
            statement.setLong(3, userId);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
                }
                return new TenantContext(
                        result.getLong("tenant_id"),
                        result.getLong("id"),
                        result.getLong("user_id"));
            }
        }
    }
}
