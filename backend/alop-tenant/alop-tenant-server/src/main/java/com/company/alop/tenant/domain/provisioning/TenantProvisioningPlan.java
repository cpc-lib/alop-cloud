package com.company.alop.tenant.domain.provisioning;

import com.company.alop.tenant.domain.model.TenantId;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Stateful provisioning baseline plan for idempotent step progression. */
public final class TenantProvisioningPlan {
    public enum StepState {
        PENDING,
        COMPLETED,
        FAILED
    }

    private final TenantId tenantId;
    private final String requestId;
    private final List<TenantProvisioningStep> orderedSteps;
    private final Map<TenantProvisioningStep, StepState> states;
    private String lastErrorCode;

    public TenantProvisioningPlan(TenantId tenantId, String requestId) {
        this.tenantId = Objects.requireNonNull(tenantId, "tenantId");
        if (requestId == null || requestId.isBlank()) {
            throw new IllegalArgumentException("requestId is required");
        }
        this.requestId = requestId.trim();
        this.orderedSteps = List.of(TenantProvisioningStep.values());
        this.states = new EnumMap<>(TenantProvisioningStep.class);
        for (TenantProvisioningStep step : orderedSteps) {
            states.put(step, StepState.PENDING);
        }
    }

    public void markCompleted(TenantProvisioningStep step) {
        Objects.requireNonNull(step, "step");
        if (states.get(step) == StepState.COMPLETED) {
            return; // Idempotent replay
        }
        states.put(step, StepState.COMPLETED);
    }

    public void markFailed(TenantProvisioningStep step, String errorCode) {
        Objects.requireNonNull(step, "step");
        if (states.get(step) == StepState.COMPLETED) {
            throw new IllegalStateException("Cannot fail an already COMPLETED step: " + step);
        }
        states.put(step, StepState.FAILED);
        this.lastErrorCode = errorCode;
    }

    public boolean isComplete() {
        return orderedSteps.stream().allMatch(s -> states.get(s) == StepState.COMPLETED);
    }

    public boolean hasFailure() {
        return states.values().stream().anyMatch(s -> s == StepState.FAILED);
    }

    public StepState stateOf(TenantProvisioningStep step) {
        return states.get(Objects.requireNonNull(step, "step"));
    }

    public TenantId tenantId() { return tenantId; }
    public String requestId() { return requestId; }
    public List<TenantProvisioningStep> orderedSteps() { return orderedSteps; }
    public String lastErrorCode() { return lastErrorCode; }
}
