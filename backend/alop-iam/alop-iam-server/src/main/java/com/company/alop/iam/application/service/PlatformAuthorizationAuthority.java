package com.company.alop.iam.application.service;

import java.sql.SQLException;

/** Live IAM authority checking the independent platform RBAC chain for a platform user. */
@FunctionalInterface
public interface PlatformAuthorizationAuthority {
    void requirePermission(long userId, String permissionCode) throws SQLException;
}
