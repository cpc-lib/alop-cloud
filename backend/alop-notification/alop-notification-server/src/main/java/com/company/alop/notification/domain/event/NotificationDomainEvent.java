package com.company.alop.notification.domain.event;

import com.company.alop.notification.api.enums.NotificationCategory;
import com.company.alop.notification.api.enums.NotificationChannel;
import java.time.Instant;
import java.util.Objects;

/**
 * Pure domain events emitted by notification aggregates.
 * Strictly excludes raw phone numbers, email addresses, and rendered bodies.
 */
public sealed interface NotificationDomainEvent
    permits NotificationDomainEvent.NotificationQueuedEvent,
        NotificationDomainEvent.NotificationSentEvent,
        NotificationDomainEvent.NotificationDeliveredEvent,
        NotificationDomainEvent.NotificationFailedEvent,
        NotificationDomainEvent.NotificationBouncedEvent,
        NotificationDomainEvent.NotificationSuppressedEvent {

  long tenantId();

  long notificationMessageId();

  Instant occurredAt();

  record NotificationQueuedEvent(
      long tenantId,
      long notificationMessageId,
      String businessType,
      long businessId,
      String ruleCode,
      String triggerKey,
      NotificationCategory category,
      Instant occurredAt) implements NotificationDomainEvent {
    public NotificationQueuedEvent {
      requirePositive(tenantId, "tenantId");
      requirePositive(notificationMessageId, "notificationMessageId");
      requirePositive(businessId, "businessId");
      Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }
  }

  record NotificationSentEvent(
      long tenantId,
      long notificationMessageId,
      long deliveryId,
      NotificationChannel channel,
      String providerCode,
      String providerMessageId,
      Instant occurredAt) implements NotificationDomainEvent {
    public NotificationSentEvent {
      requirePositive(tenantId, "tenantId");
      requirePositive(notificationMessageId, "notificationMessageId");
      requirePositive(deliveryId, "deliveryId");
      Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }
  }

  record NotificationDeliveredEvent(
      long tenantId,
      long notificationMessageId,
      long deliveryId,
      NotificationChannel channel,
      String providerMessageId,
      Instant occurredAt) implements NotificationDomainEvent {
    public NotificationDeliveredEvent {
      requirePositive(tenantId, "tenantId");
      requirePositive(notificationMessageId, "notificationMessageId");
      requirePositive(deliveryId, "deliveryId");
      Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }
  }

  record NotificationFailedEvent(
      long tenantId,
      long notificationMessageId,
      long deliveryId,
      NotificationChannel channel,
      NotificationCategory category,
      String reasonCode,
      boolean integrationTaskRequired,
      Instant occurredAt) implements NotificationDomainEvent {
    public NotificationFailedEvent {
      requirePositive(tenantId, "tenantId");
      requirePositive(notificationMessageId, "notificationMessageId");
      requirePositive(deliveryId, "deliveryId");
      Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }
  }

  record NotificationBouncedEvent(
      long tenantId,
      long notificationMessageId,
      long deliveryId,
      NotificationChannel channel,
      String addressHash,
      String reasonCode,
      Instant occurredAt) implements NotificationDomainEvent {
    public NotificationBouncedEvent {
      requirePositive(tenantId, "tenantId");
      requirePositive(notificationMessageId, "notificationMessageId");
      requirePositive(deliveryId, "deliveryId");
      Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }
  }

  record NotificationSuppressedEvent(
      long tenantId,
      long notificationMessageId,
      Long deliveryId,
      NotificationChannel channel,
      String reasonCode,
      Instant occurredAt) implements NotificationDomainEvent {
    public NotificationSuppressedEvent {
      requirePositive(tenantId, "tenantId");
      requirePositive(notificationMessageId, "notificationMessageId");
      Objects.requireNonNull(occurredAt, "occurredAt must not be null");
    }
  }

  private static void requirePositive(long value, String field) {
    if (value <= 0) {
      throw new IllegalArgumentException(field + " must be positive");
    }
  }
}
