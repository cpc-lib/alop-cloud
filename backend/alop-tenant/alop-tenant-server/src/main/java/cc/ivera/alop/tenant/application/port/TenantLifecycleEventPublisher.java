package cc.ivera.alop.tenant.application.port;

import cc.ivera.alop.tenant.domain.tenant.Tenant;
import cc.ivera.alop.tenant.domain.tenant.TenantStatus;
import java.sql.Connection;
import java.sql.SQLException;

/** Enqueues versioned Tenant lifecycle domain events inside the caller's JDBC write transaction. */
@FunctionalInterface
public interface TenantLifecycleEventPublisher {
    void publish(Connection connection, Tenant tenant, TenantStatus previousStatus,
            long actorUserId, String reason, String traceId) throws SQLException;
}
