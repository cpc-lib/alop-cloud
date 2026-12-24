package com.company.alop.notification.infrastructure.mq;

import com.company.alop.notification.api.event.NotificationEventTypes;
import com.company.alop.notification.api.event.NotificationLifecycleEvent;
import com.company.alop.notification.domain.event.NotificationDomainEvent;

/**
 * Outbound publisher port translating pure domain events into PII-free MQ lifecycle envelopes.
 */
@FunctionalInterface
public interface NotificationEventPublisher {

  void publish(NotificationLifecycleEvent event);

  static NotificationLifecycleEvent toLifecycleEvent(
      NotificationDomainEvent domainEvent, String businessType, long businessId, String triggerKey) {
    return switch (domainEvent) {
      case NotificationDomainEvent.NotificationQueuedEvent e -> new NotificationLifecycleEvent(
          NotificationEventTypes.NOTIFICATION_QUEUED, e.tenantId(), e.notificationMessageId(),
          null, null, e.category(), e.businessType(), e.businessId(), e.triggerKey(),
          "QUEUED", null, e.occurredAt());
      case NotificationDomainEvent.NotificationSentEvent e -> new NotificationLifecycleEvent(
          NotificationEventTypes.NOTIFICATION_SENT, e.tenantId(), e.notificationMessageId(),
          e.deliveryId(), e.channel(), null, businessType, businessId, triggerKey,
          "SENT", null, e.occurredAt());
      case NotificationDomainEvent.NotificationDeliveredEvent e -> new NotificationLifecycleEvent(
          NotificationEventTypes.NOTIFICATION_DELIVERED, e.tenantId(), e.notificationMessageId(),
          e.deliveryId(), e.channel(), null, businessType, businessId, triggerKey,
          "DELIVERED", null, e.occurredAt());
      case NotificationDomainEvent.NotificationFailedEvent e -> new NotificationLifecycleEvent(
          NotificationEventTypes.NOTIFICATION_FAILED, e.tenantId(), e.notificationMessageId(),
          e.deliveryId(), e.channel(), e.category(), businessType, businessId, triggerKey,
          "FAILED", e.reasonCode(), e.occurredAt());
      case NotificationDomainEvent.NotificationBouncedEvent e -> new NotificationLifecycleEvent(
          NotificationEventTypes.NOTIFICATION_BOUNCED, e.tenantId(), e.notificationMessageId(),
          e.deliveryId(), e.channel(), null, businessType, businessId, triggerKey,
          "BOUNCED", e.reasonCode(), e.occurredAt());
      case NotificationDomainEvent.NotificationSuppressedEvent e -> new NotificationLifecycleEvent(
          NotificationEventTypes.NOTIFICATION_SUPPRESSED, e.tenantId(), e.notificationMessageId(),
          e.deliveryId(), e.channel(), null, businessType, businessId, triggerKey,
          "SUPPRESSED", e.reasonCode(), e.occurredAt());
    };
  }
}
