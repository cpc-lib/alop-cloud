package com.company.alop.notification.api.dto;

/**
 * Read-model DTO representing a logical notification message.
 */
public record NotificationMessageDto(
    long id,
    long tenantId,
    String messageNo,
    String category,
    String businessType,
    long businessId,
    String ruleCode,
    String triggerKey,
    String status,
    String dedupKey) {}
