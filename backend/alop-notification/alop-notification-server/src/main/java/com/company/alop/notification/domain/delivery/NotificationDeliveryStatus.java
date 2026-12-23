package com.company.alop.notification.domain.delivery;

public enum NotificationDeliveryStatus {
  PENDING,
  SENDING,
  SENT,
  DELIVERED,
  RETRY_WAIT,
  FAILED,
  BOUNCED,
  REJECTED,
  SUPPRESSED,
  CANCELLED
}
