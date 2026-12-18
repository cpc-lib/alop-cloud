package com.company.alop.iam.application.service;

import com.company.alop.framework.common.tenant.TenantContext;
import java.sql.SQLException;

/** Live IAM membership authority verifying active user, tenant, and membership alignment. */
@FunctionalInterface
public interface MembershipAuthority {
    TenantContext verify(long userId, long tenantId, long membershipId) throws SQLException;
}
