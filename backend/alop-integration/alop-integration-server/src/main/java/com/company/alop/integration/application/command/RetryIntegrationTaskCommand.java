package com.company.alop.integration.application.command;

/** Command to retry an IntegrationTask. */
public record RetryIntegrationTaskCommand(
        long tenantId,
        long operatorId,
        long taskId,
        String reason,
        String traceId) {
}
