package com.company.alop.workflow.api.enums;

/** Status lifecycle of a workflow business process link. */
public enum WorkflowProcessStatus {
    RUNNING,
    APPROVED,
    REJECTED,
    CANCELLED,
    TERMINATED;

    public boolean isTerminal() {
        return this != RUNNING;
    }
}
