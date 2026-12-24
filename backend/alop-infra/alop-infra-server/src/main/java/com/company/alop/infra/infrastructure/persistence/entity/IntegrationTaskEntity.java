package com.company.alop.infra.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence entity for {@code integration_task}. */
public record IntegrationTaskEntity(
        long id,
        long tenantId,
        String taskType,
        String businessRef,
        String status,
        int retryCount,
        int maxRetries,
        LocalDateTime nextRetryAt,
        String lastErrorCode,
        String lastErrorMessage,
        Long ownerId,
        String resolutionNote,
        int version,
        LocalDateTime createdAt,
        LocalDateTime updatedAt) {
}
