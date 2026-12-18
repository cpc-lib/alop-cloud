package com.company.alop.tenant.application.port;

import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantStatus;
import java.sql.Connection;
import java.sql.SQLException;

/** Enqueues versioned Tenant lifecycle domain events inside the caller's JDBC write transaction. */
@FunctionalInterface
public interface TenantLifecycleEventPublisher {
    void publish(Connection connection, Tenant tenant, TenantStatus previousStatus,
            long actorUserId, String reason, String traceId) throws SQLException;
}
