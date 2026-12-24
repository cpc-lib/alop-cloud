package com.company.alop.workflow.application.command;

/** Command to complete a pending human approval task with optimistic version CAS. */
public record CompleteWorkflowTaskCommand(
        long tenantId,
        long actorId,
        long taskId,
        String decision,
        String comment,
        int expectedTaskVersion) {

    public CompleteWorkflowTaskCommand {
        if (tenantId <= 0 || actorId <= 0 || taskId <= 0) {
            throw new IllegalArgumentException("tenantId, actorId, and taskId must be positive");
        }
        if (decision == null || decision.isBlank()) {
            throw new IllegalArgumentException("decision must not be blank");
        }
        if (expectedTaskVersion < 0) {
            throw new IllegalArgumentException("expectedTaskVersion must be non-negative");
        }
        decision = decision.trim();
    }
}
