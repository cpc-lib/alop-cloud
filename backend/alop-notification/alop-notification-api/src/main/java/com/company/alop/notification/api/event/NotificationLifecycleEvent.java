package com.company.alop.notification.api.event;

import com.company.alop.notification.api.enums.NotificationCategory;
import com.company.alop.notification.api.enums.NotificationChannel;
import java.time.Instant;
import java.util.Objects;

/**
 * Outbound lifecycle event envelope for notification state transitions.
 * Strictly excludes raw phone numbers, email addresses, and message bodies.
 */
public record NotificationLifecycleEvent(
    String eventType,
    long tenantId,
    long notificationMessageId,
    Long deliveryId,
    NotificationChannel channel,
    NotificationCategory category,
    String businessType,
    long businessId,
    String triggerKey,
    String status,
    String reasonCode,
    Instant occurredAt) {

  public NotificationLifecycleEvent {
    if (eventType == null || eventType.isBlank()) {
      throw new IllegalArgumentException("eventType must not be blank");
    }
    if (tenantId <= 0 || notificationMessageId <= 0 || businessId <= 0) {
      throw new IllegalArgumentException("tenantId, notificationMessageId, and businessId must be positive");
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }
}
