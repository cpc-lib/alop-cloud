package com.company.alop.notification.application.saga;

import com.company.alop.notification.api.enums.FallbackPolicy;
import com.company.alop.notification.api.enums.NotificationCategory;
import com.company.alop.notification.api.enums.NotificationChannel;
import com.company.alop.notification.domain.delivery.NotificationDeliveryStatus;
import com.company.alop.notification.domain.policy.FallbackPolicyEvaluator;
import com.company.alop.notification.domain.retry.RetryPolicy;
import com.company.alop.notification.domain.specification.IntegrationTaskRequiredSpecification;
import java.time.Duration;
import java.util.Objects;
import java.util.Optional;

/**
 * Coordinates retry backoff, channel fallback, and IntegrationTask escalation
 * after a delivery attempt finishes. Never falls back or retries blindly on UNKNOWN.
 */
public final class NotificationFallbackCoordinator {

  public enum NextActionType {
    NONE,
    WAIT_FOR_RECEIPT,
    SCHEDULE_RETRY,
    TRIGGER_FALLBACK,
    CREATE_INTEGRATION_TASK
  }

  public record CoordinationPlan(
      NextActionType action,
      NotificationChannel fallbackChannel,
      Duration retryDelay,
      String reasonCode) {}

  public CoordinationPlan planNextStep(
      FallbackPolicy fallbackPolicy,
      NotificationCategory category,
      NotificationChannel channel,
      NotificationDeliveryStatus currentStatus,
      boolean resultUncertain,
      int retryCount,
      String reasonCode) {
    Objects.requireNonNull(fallbackPolicy, "fallbackPolicy must not be null");
    Objects.requireNonNull(category, "category must not be null");
    Objects.requireNonNull(channel, "channel must not be null");
    Objects.requireNonNull(currentStatus, "currentStatus must not be null");

    if (resultUncertain) {
      return new CoordinationPlan(NextActionType.WAIT_FOR_RECEIPT, null, null, "RESULT_UNCERTAIN");
    }
    if (currentStatus == NotificationDeliveryStatus.SENT
        || currentStatus == NotificationDeliveryStatus.DELIVERED) {
      return new CoordinationPlan(NextActionType.NONE, null, null, "COMPLETED");
    }
    if (currentStatus == NotificationDeliveryStatus.RETRY_WAIT
        && RetryPolicy.canRetry(retryCount, reasonCode, false)) {
      return new CoordinationPlan(
          NextActionType.SCHEDULE_RETRY,
          null,
          RetryPolicy.nextBackoff(retryCount + 1),
          reasonCode);
    }
    Optional<NotificationChannel> fallback = FallbackPolicyEvaluator.nextFallbackChannel(
        fallbackPolicy, channel, currentStatus, false);
    if (fallback.isPresent()) {
      return new CoordinationPlan(
          NextActionType.TRIGGER_FALLBACK, fallback.get(), null, reasonCode);
    }
    if (IntegrationTaskRequiredSpecification.isSatisfiedBy(category, currentStatus, false)) {
      return new CoordinationPlan(
          NextActionType.CREATE_INTEGRATION_TASK, null, null, reasonCode);
    }
    return new CoordinationPlan(NextActionType.NONE, null, null, reasonCode);
  }
}
