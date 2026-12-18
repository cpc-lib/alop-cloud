package com.company.alop.tenant.application.port;

import com.company.alop.tenant.domain.tenant.TenantStatus;
import java.sql.SQLException;
import java.util.Optional;

/** Lock-free live read-only port for checking a Tenant's current lifecycle status. */
@FunctionalInterface
public interface TenantAdmissionRepository {
    Optional<TenantStatus> findStatusById(long tenantId) throws SQLException;
}
