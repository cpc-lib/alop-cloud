package com.company.alop.tenant.infrastructure.security;

import com.company.alop.tenant.application.port.TenantTerminationReadinessPort;
import com.company.alop.tenant.domain.tenant.TenantTerminationReadiness;

/**
 * Default fail-closed readiness adapter until downstream payment, refund, invoice,
 * reconciliation, and retention closure checkers are implemented.
 */
public final class FailClosedTenantTerminationReadinessChecker implements TenantTerminationReadinessPort {
    @Override
    public TenantTerminationReadiness check(long tenantId) {
        return TenantTerminationReadiness.blocked();
    }
}
