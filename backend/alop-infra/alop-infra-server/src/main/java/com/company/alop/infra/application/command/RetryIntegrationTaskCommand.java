package com.company.alop.infra.application.command;

/** Command corresponding to {@code RetryIntegrationTask} in {@code DOMAIN-SPEC.md}. */
public record RetryIntegrationTaskCommand(
        long tenantId,
        long actorId,
        long taskId,
        int expectedVersion,
        String traceId) {
}
