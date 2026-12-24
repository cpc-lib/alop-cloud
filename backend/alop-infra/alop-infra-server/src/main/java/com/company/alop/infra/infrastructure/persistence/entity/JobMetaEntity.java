package com.company.alop.infra.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence entity for scheduled {@code job_meta}. */
public record JobMetaEntity(
        long id,
        long tenantId,
        String jobName,
        String cronExpression,
        String ownerService,
        String status,
        LocalDateTime lastRunAt,
        String lastRunStatus,
        LocalDateTime nextRunAt,
        int version,
        LocalDateTime updatedAt) {
}
