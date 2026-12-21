package com.company.alop.iam.infrastructure.persistence.repository;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.CommonErrors;
import com.company.alop.framework.common.tenant.TenantContext;
import com.company.alop.iam.application.service.MembershipAuthority;
import java.sql.SQLException;
import java.util.Map;
import java.util.Objects;
import javax.sql.DataSource;
import org.apache.ibatis.session.SqlSessionFactory;

/**
 * Live MyBatis-Plus + XML authority over IAM-owned platform_user and tenant_user_membership tables.
 * Never reads Tenant-owned tables or caches positive decisions.
 */
public final class JdbcMembershipAuthority implements MembershipAuthority {
    private final SqlSessionFactory sqlSessionFactory;

    public JdbcMembershipAuthority(DataSource dataSource) {
        this(IamMapperSupport.factoryFrom(dataSource));
    }

    public JdbcMembershipAuthority(SqlSessionFactory sqlSessionFactory) {
        this.sqlSessionFactory =
                Objects.requireNonNull(sqlSessionFactory, "sqlSessionFactory must not be null");
    }

    @Override
    public TenantContext verify(long userId, long tenantId, long membershipId) throws SQLException {
        if (userId <= 0 || tenantId <= 0 || membershipId <= 0) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        Map<String, Object> row = IamMapperSupport.inAutoCommitSession(sqlSessionFactory,
                mapper -> mapper.findActiveMembershipAuthority(membershipId, tenantId, userId));
        if (row == null) {
            throw new BusinessException(CommonErrors.TENANT_ACCESS_DENIED);
        }
        return new TenantContext(
                ((Number) IamMapperSupport.col(row, "tenant_id")).longValue(),
                ((Number) IamMapperSupport.col(row, "id")).longValue(),
                ((Number) IamMapperSupport.col(row, "user_id")).longValue());
    }
}
