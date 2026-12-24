package com.company.alop.infra.api.dto;

import com.company.alop.infra.api.enums.JobStatus;
import java.time.Instant;

/** Read model for scheduled job metadata. */
public record JobMetaDto(
        long id,
        long tenantId,
        String jobName,
        String cronExpression,
        String ownerService,
        JobStatus status,
        Instant lastRunAt,
        String lastRunStatus,
        Instant nextRunAt,
        int version,
        Instant updatedAt) {
}
