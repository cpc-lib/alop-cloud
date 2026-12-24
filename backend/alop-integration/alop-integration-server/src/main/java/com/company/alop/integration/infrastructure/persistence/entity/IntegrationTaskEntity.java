package com.company.alop.integration.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/** Persistence entity mapping to {@code integration_task}. */
public record IntegrationTaskEntity(
        long id,
        long tenantId,
        String taskType,
        String businessType,
        Long businessId,
        String eventId,
        String status,
        int retryCount,
        String lastErrorCode,
        String lastErrorMessage,
        Long ownerUserId,
        boolean manualRequired,
        LocalDateTime updatedAt) {
}
