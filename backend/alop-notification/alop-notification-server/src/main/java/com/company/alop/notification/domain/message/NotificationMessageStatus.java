package com.company.alop.notification.domain.message;

public enum NotificationMessageStatus {
  CREATED,
  QUEUED,
  PROCESSING,
  COMPLETED,
  PARTIALLY_COMPLETED,
  FAILED,
  CANCELLED
}
