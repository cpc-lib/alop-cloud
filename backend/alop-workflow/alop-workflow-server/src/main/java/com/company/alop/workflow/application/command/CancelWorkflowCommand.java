package com.company.alop.workflow.application.command;

/** Command to cancel a running workflow process link. */
public record CancelWorkflowCommand(
        long tenantId,
        long actorId,
        long instanceRecordId,
        int expectedVersion,
        String reason) {

    public CancelWorkflowCommand {
        if (tenantId <= 0 || actorId <= 0 || instanceRecordId <= 0) {
            throw new IllegalArgumentException("tenantId, actorId, and instanceRecordId must be positive");
        }
        if (expectedVersion < 0) {
            throw new IllegalArgumentException("expectedVersion must be non-negative");
        }
    }
}
