package com.company.alop.workflow.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence entity mirroring the {@code workflow_instance} table. */
public record WorkflowInstanceEntity(
        long id,
        long tenantId,
        String instanceId,
        String processKey,
        int processVersion,
        String businessType,
        long businessId,
        long starterId,
        String status,
        String variablesJson,
        int version,
        LocalDateTime startedAt,
        LocalDateTime completedAt) {}
