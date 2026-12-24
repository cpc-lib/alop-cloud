package com.company.alop.infra.application.command;

import java.time.Instant;

/** Command to register scheduled job metadata. */
public record RegisterJobMetaCommand(
        long tenantId,
        long actorId,
        String jobName,
        String cronExpression,
        String ownerService,
        Instant nextRunAt,
        String traceId) {
}
