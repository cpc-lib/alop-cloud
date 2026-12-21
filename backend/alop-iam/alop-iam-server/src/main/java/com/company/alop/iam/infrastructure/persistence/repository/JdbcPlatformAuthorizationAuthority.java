package com.company.alop.iam.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.iam.application.service.PlatformAuthorizationAuthority;
import java.sql.SQLException;
import java.util.Objects;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Live MyBatis-Plus + XML authority over IAM's five independent platform authorization tables.
 * Never reads tenant_user_membership, role, or user_role.
 */
public final class JdbcPlatformAuthorizationAuthority implements PlatformAuthorizationAuthority {
    private final SqlSessionFactory sqlSessionFactory;

    public JdbcPlatformAuthorizationAuthority(DataSource dataSource) {
        this(IamMapperSupport.factoryFrom(dataSource));
    }

    public JdbcPlatformAuthorizationAuthority(SqlSessionFactory sqlSessionFactory) {
        this.sqlSessionFactory =
                Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    }

    @Override
    public void requirePermission(long userId, String permissionCode) throws SQLException {
        if (userId <= 0 || permissionCode == null || permissionCode.isBlank()
                || permissionCode.length() > 128) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        Integer matched = IamMapperSupport.inAutoCommitSession(sqlSessionFactory,
                mapper -> mapper.findPlatformPermission(userId, permissionCode));
        if (matched == null) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
    }
}
