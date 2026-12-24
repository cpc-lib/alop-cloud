package com.company.alop.infra.api.dto;

import com.company.alop.infra.api.enums.IntegrationTaskStatus;
import java.time.Instant;

/** Read model for a platform integration retry/recovery task. */
public record IntegrationTaskDto(
        long id,
        long tenantId,
        String taskType,
        String businessRef,
        IntegrationTaskStatus status,
        int retryCount,
        int maxRetries,
        Instant nextRetryAt,
        String lastErrorCode,
        String lastErrorMessage,
        Long ownerId,
        String resolutionNote,
        int version,
        Instant createdAt,
        Instant updatedAt) {
}
