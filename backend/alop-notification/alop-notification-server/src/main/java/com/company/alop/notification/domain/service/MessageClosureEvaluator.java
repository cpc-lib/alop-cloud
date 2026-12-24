package com.company.alop.notification.domain.service;

import com.company.alop.notification.domain.delivery.NotificationDeliveryStatus;
import com.company.alop.notification.domain.message.NotificationMessageStatus;
import java.util.Collection;

/**
 * Pure domain service deriving logical NotificationMessage closure status from its
 * delivery statuses (DOMAIN-SPEC sections 14, 27; STATE-MACHINE.md).
 */
public final class MessageClosureEvaluator {

  private MessageClosureEvaluator() {}

  public static NotificationMessageStatus evaluate(
      Collection<NotificationDeliveryStatus> deliveryStatuses,
      boolean hasRemainingFallbackOrRetry) {
    if (deliveryStatuses == null || deliveryStatuses.isEmpty()) {
      return NotificationMessageStatus.FAILED;
    }
    if (hasRemainingFallbackOrRetry) {
      return NotificationMessageStatus.PROCESSING;
    }
    int succeeded = 0;
    int failed = 0;
    int inFlight = 0;
    for (NotificationDeliveryStatus s : deliveryStatuses) {
      switch (s) {
        case SENT, DELIVERED -> succeeded++;
        case FAILED, REJECTED, BOUNCED, SUPPRESSED, CANCELLED -> failed++;
        case PENDING, SENDING, RETRY_WAIT -> inFlight++;
      }
    }
    if (inFlight > 0) {
      return NotificationMessageStatus.PROCESSING;
    }
    if (succeeded > 0 && failed == 0) {
      return NotificationMessageStatus.COMPLETED;
    }
    if (succeeded > 0) {
      return NotificationMessageStatus.PARTIALLY_COMPLETED;
    }
    return NotificationMessageStatus.FAILED;
  }
}
