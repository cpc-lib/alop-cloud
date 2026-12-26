package cc.ivera.alop.tenant.application.port;

import cc.ivera.alop.tenant.domain.tenant.Tenant;
import cc.ivera.alop.tenant.domain.tenant.TenantStatus;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Optional;

/**
 * Optimistic-CAS persistence port for Tenant lifecycle transitions.
 * Never uses pessimistic SELECT ... FOR UPDATE locks.
 */
public interface TenantLifecycleRepository {
    Optional<Tenant> findById(Connection connection, long tenantId) throws SQLException;

    void compareAndUpdateLifecycle(Connection connection, Tenant tenant, TenantStatus expectedStatus,
            long expectedVersion, long updatedBy) throws SQLException;
}
