package com.company.alop.integration.api.dto;

import com.company.alop.integration.api.enums.IntegrationTaskStatus;

/** Public DTO describing an IntegrationTask. */
public record IntegrationTaskDto(
        long id,
        long tenantId,
        String taskType,
        String businessType,
        Long businessId,
        String eventId,
        IntegrationTaskStatus status,
        int retryCount,
        String lastErrorCode,
        String lastErrorMessage,
        boolean manualRequired) {
}
