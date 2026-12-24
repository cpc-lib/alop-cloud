package com.company.alop.infra.application.command;

/** Command to register a new {@code IntegrationTask} for a failed/DEAD/UNKNOWN integration path. */
public record CreateIntegrationTaskCommand(
        long tenantId,
        long actorId,
        String taskType,
        String businessRef,
        int maxRetries,
        String errorCode,
        String errorMessage,
        Long ownerId,
        String traceId) {
}
