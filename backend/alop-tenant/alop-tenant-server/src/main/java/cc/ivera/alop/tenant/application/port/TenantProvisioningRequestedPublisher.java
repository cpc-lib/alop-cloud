package cc.ivera.alop.tenant.application.port;

import cc.ivera.alop.tenant.application.command.CreateTenantCommand;
import cc.ivera.alop.tenant.domain.tenant.Tenant;
import java.sql.Connection;
import java.sql.SQLException;

/** Publishes the Tenant provisioning request into the caller-owned local transaction. */
@FunctionalInterface
public interface TenantProvisioningRequestedPublisher {
    void publish(Connection connection, Tenant tenant, CreateTenantCommand command) throws SQLException;
}
