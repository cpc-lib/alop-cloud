package com.company.alop.iam.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.iam.application.service.PlatformAuthorizationAuthority;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Objects;
import javax.sql.DataSource;

/**
 * Live JDBC authority over IAM's five independent platform authorization tables.
 * Never reads tenant_user_membership, role, or user_role.
 */
public final class JdbcPlatformAuthorizationAuthority implements PlatformAuthorizationAuthority {
    private static final String SQL = """
            SELECT 1
              FROM platform_user AS u
              JOIN platform_user_role AS ur ON ur.user_id = u.id AND ur.status = 'ACTIVE'
              JOIN platform_role AS r ON r.id = ur.role_id AND r.status = 'ACTIVE'
              JOIN platform_role_permission AS rp ON rp.role_id = r.id
              JOIN platform_permission AS p ON p.id = rp.permission_id AND p.status = 'ACTIVE'
             WHERE u.id = ? AND u.status = 'ACTIVE' AND p.permission_code = ?
             LIMIT 1
            """;

    private final DataSource dataSource;

    public JdbcPlatformAuthorizationAuthority(DataSource dataSource) {
        this.dataSource = Objects.requireNonNull(dataSource, "dataSource");
    }

    @Override
    public void requirePermission(long userId, String permissionCode) throws SQLException {
        if (userId <= 0 || permissionCode == null || permissionCode.isBlank()
                || permissionCode.length() > 128) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        try (Connection connection = dataSource.getConnection();
             PreparedStatement statement = connection.prepareStatement(SQL)) {
            statement.setLong(1, userId);
            statement.setString(2, permissionCode);
            try (ResultSet result = statement.executeQuery()) {
                if (!result.next()) {
                    throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
                }
            }
        }
    }

    static String querySql() {
        return SQL;
    }
}
