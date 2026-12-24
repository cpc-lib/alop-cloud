package com.company.alop.notification.infrastructure.client;

import com.company.alop.notification.api.enums.NotificationCategory;
import com.company.alop.notification.api.enums.NotificationChannel;
import java.time.Instant;

/**
 * Anticorruption port creating a visible IntegrationTask when a TRANSACTIONAL or LEGAL
 * notification exhausts retries or reaches a non-retryable terminal failure.
 */
@FunctionalInterface
public interface IntegrationTaskPort {

  record IntegrationTaskRequest(
      long tenantId,
      long notificationMessageId,
      long deliveryId,
      NotificationCategory category,
      NotificationChannel channel,
      String reasonCode,
      Instant occurredAt) {}

  void createEscalationTask(IntegrationTaskRequest request);

  static IntegrationTaskPort noOp() {
    return request -> {};
  }
}
