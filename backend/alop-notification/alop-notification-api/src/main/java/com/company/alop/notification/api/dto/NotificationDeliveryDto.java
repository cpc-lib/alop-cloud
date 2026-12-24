package com.company.alop.notification.api.dto;

/**
 * Read-model DTO representing a single channel delivery attempt summary.
 */
public record NotificationDeliveryDto(
    long id,
    long tenantId,
    long notificationMessageId,
    String channel,
    String templateCode,
    int templateVersion,
    String providerCode,
    String providerMessageId,
    String status,
    int retryCount,
    int version) {}
