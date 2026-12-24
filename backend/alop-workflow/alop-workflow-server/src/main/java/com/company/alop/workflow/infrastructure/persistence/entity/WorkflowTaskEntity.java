package com.company.alop.workflow.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence entity mirroring the {@code workflow_task} table. */
public record WorkflowTaskEntity(
        long id,
        long tenantId,
        long workflowInstanceId,
        String taskKey,
        String taskName,
        String assigneeRole,
        Long assigneeId,
        String status,
        String decision,
        String comment,
        int version,
        LocalDateTime createdAt,
        LocalDateTime completedAt) {}
