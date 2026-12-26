package cc.ivera.alop.tenant.application.port;

import cc.ivera.alop.tenant.domain.tenant.TenantTerminationReadiness;

/**
 * Port checking cross-module operational and financial closure before a TERMINATING tenant
 * can transition to TERMINATED. Executed outside any database write transaction.
 */
@FunctionalInterface
public interface TenantTerminationReadinessPort {
    TenantTerminationReadiness check(long tenantId);
}
