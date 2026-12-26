package cc.ivera.alop.integration.api.dto;

import cc.ivera.alop.integration.api.enums.IntegrationTaskStatus;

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
