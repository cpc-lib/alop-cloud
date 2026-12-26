package cc.ivera.alop.tenant.application.port;

import cc.ivera.alop.tenant.domain.tenant.TenantStatus;
import java.sql.SQLException;
import java.util.Optional;

/** Lock-free live read-only port for checking a Tenant's current lifecycle status. */
@FunctionalInterface
public interface TenantAdmissionRepository {
    Optional<TenantStatus> findStatusById(long tenantId) throws SQLException;
}
