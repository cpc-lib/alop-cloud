package com.company.alop.tenant.application.saga;

import com.company.alop.tenant.domain.retention.TenantRetentionCheck;
import com.company.alop.tenant.domain.retention.TenantRetentionPolicy;
import com.company.alop.tenant.domain.tenant.Tenant;
import com.company.alop.tenant.domain.tenant.TenantTerminationReadiness;
import java.time.Instant;
import java.util.Objects;

/**
 * Coordinates termination closure checks combining in-flight settlement readiness
 * with data retention/export prerequisites before transitioning to TERMINATED.
 */
public final class TenantRetentionSaga {
    public record ClosureEvaluation(
            boolean readyToFinalize,
            String blockingReason) {
    }

    public ClosureEvaluation evaluateClosure(TenantRetentionPolicy policy,
            Instant terminationRequestedAt, boolean exportCompleted,
            TenantTerminationReadiness settlementReadiness, Instant now) {
        Objects.requireNonNull(settlementReadiness, "settlementReadiness");
        if (!settlementReadiness.isReady()) {
            return new ClosureEvaluation(false, "IN_FLIGHT_SETTLEMENT_PENDING");
        }
        TenantRetentionCheck retentionCheck = TenantRetentionCheck.evaluate(
                policy, terminationRequestedAt, exportCompleted, now);
        if (!retentionCheck.allowed()) {
            return new ClosureEvaluation(false, retentionCheck.blockingReason());
        }
        return new ClosureEvaluation(true, null);
    }

    public void finalizeIfReady(Tenant tenant, TenantRetentionPolicy policy,
            Instant terminationRequestedAt, boolean exportCompleted,
            TenantTerminationReadiness settlementReadiness, Instant now) {
        Objects.requireNonNull(tenant, "tenant");
        ClosureEvaluation evaluation = evaluateClosure(
                policy, terminationRequestedAt, exportCompleted, settlementReadiness, now);
        if (!evaluation.readyToFinalize()) {
            tenant.finalizeTermination(TenantTerminationReadiness.blocked());
        }
        tenant.finalizeTermination(TenantTerminationReadiness.ready());
    }
}
