package com.company.alop.iam.application.service;

import java.sql.SQLException;

/** Application boundary for verifying a platform JWT and active platform permission. */
@FunctionalInterface
public interface PlatformAuthorizationService {
    PlatformAuthorizationDecision authorize(String accessToken, String permissionCode)
            throws SQLException;
}
