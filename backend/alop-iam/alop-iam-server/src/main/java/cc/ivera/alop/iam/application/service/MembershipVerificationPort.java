package cc.ivera.alop.iam.application.service;

import cc.ivera.alop.framework.common.tenant.TenantContext;
import java.sql.SQLException;

/** Application port for internal live membership verification. */
@FunctionalInterface
public interface MembershipVerificationPort {
    TenantContext verify(String accessToken, long selectedTenantId) throws SQLException;
}
