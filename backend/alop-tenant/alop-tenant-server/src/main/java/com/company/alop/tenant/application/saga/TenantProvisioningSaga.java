package com.company.alop.tenant.application.saga;

import com.company.alop.tenant.domain.model.TenantId;
import com.company.alop.tenant.domain.provisioning.TenantProvisioningPlan;
import com.company.alop.tenant.domain.provisioning.TenantProvisioningStep;
import com.company.alop.tenant.domain.tenant.Tenant;
import java.util.Objects;

/** Coordinates idempotent tenant baseline provisioning before activating the aggregate. */
public final class TenantProvisioningSaga {
    private final TenantProvisioningPlan plan;

    public TenantProvisioningSaga(TenantId tenantId, String requestId) {
        this.plan = new TenantProvisioningPlan(tenantId, requestId);
    }

    public void completeBaselineStep(TenantProvisioningStep step) {
        if (step == TenantProvisioningStep.ACTIVATE_TENANT) {
            throw new IllegalArgumentException("Use completeActivation(Tenant) for final activation");
        }
        plan.markCompleted(step);
    }

    public void recordFailure(TenantProvisioningStep step, String errorCode) {
        plan.markFailed(step, errorCode);
    }

    public void completeActivation(Tenant tenant) {
        Objects.requireNonNull(tenant, "tenant");
        if (tenant.id() != plan.tenantId().value()) {
            throw new IllegalArgumentException("Tenant does not match provisioning saga");
        }
        for (TenantProvisioningStep step : TenantProvisioningStep.values()) {
            if (step != TenantProvisioningStep.ACTIVATE_TENANT
                    && plan.stateOf(step) != TenantProvisioningPlan.StepState.COMPLETED) {
                throw new IllegalStateException("Prerequisite step not completed: " + step);
            }
        }
        tenant.provisionSucceeded();
        plan.markCompleted(TenantProvisioningStep.ACTIVATE_TENANT);
    }

    public TenantProvisioningPlan plan() {
        return plan;
    }
}
