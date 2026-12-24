package com.company.alop.infra.application.command;

/** Command corresponding to {@code MarkIntegrationResolved} in {@code DOMAIN-SPEC.md}. */
public record ResolveIntegrationTaskCommand(
        long tenantId,
        long actorId,
        long taskId,
        String resolutionNote,
        int expectedVersion,
        String traceId) {
}
