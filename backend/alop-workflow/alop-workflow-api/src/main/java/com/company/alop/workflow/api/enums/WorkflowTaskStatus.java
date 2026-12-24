package com.company.alop.workflow.api.enums;

/** Status lifecycle of a projected workflow human task. */
public enum WorkflowTaskStatus {
    PENDING,
    APPROVED,
    REJECTED,
    CANCELLED,
    DELEGATED;

    public boolean isActionable() {
        return this == PENDING || this == DELEGATED;
    }
}
