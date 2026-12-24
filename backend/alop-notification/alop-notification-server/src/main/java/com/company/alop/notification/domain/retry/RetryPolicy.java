package com.company.alop.notification.domain.retry;

import com.company.alop.notification.api.enums.NotificationCategory;
import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Delivery retry backoff policy from DOMAIN-SPEC section 22:
 * 1 min -> 5 min -> 30 min -> 2 h (max 4 retries).
 * Non-retryable failures terminate immediately; TRANSACTIONAL/LEGAL failures always require
 * a visible IntegrationTask so no critical notice is silently lost.
 */
public final class RetryPolicy {

  private static final List<Duration> BACKOFF_SCHEDULE = List.of(
      Duration.ofMinutes(1),
      Duration.ofMinutes(5),
      Duration.ofMinutes(30),
      Duration.ofHours(2));

  private static final Set<String> NON_RETRYABLE_REASONS = Set.of(
      "INVALID_ADDRESS",
      "UNSUBSCRIBED",
      "TEMPLATE_INVALID",
      "SUPPRESSED",
      "MALFORMED_PAYLOAD");

  private RetryPolicy() {}

  public static int maxRetries() {
    return BACKOFF_SCHEDULE.size();
  }

  public static boolean isRetryableReason(String reasonCode) {
    if (reasonCode == null || reasonCode.isBlank()) {
      return true;
    }
    return !NON_RETRYABLE_REASONS.contains(reasonCode.trim().toUpperCase(Locale.ROOT));
  }

  public static boolean canRetry(int currentRetryCount, String reasonCode, boolean resultUncertain) {
    if (resultUncertain) {
      return false;
    }
    if (!isRetryableReason(reasonCode)) {
      return false;
    }
    return currentRetryCount >= 0 && currentRetryCount < BACKOFF_SCHEDULE.size();
  }

  public static Duration nextBackoff(int failedAttemptCount) {
    if (failedAttemptCount <= 0) {
      return BACKOFF_SCHEDULE.get(0);
    }
    int idx = Math.min(failedAttemptCount - 1, BACKOFF_SCHEDULE.size() - 1);
    return BACKOFF_SCHEDULE.get(idx);
  }

  public static boolean requiresIntegrationTaskOnFinalFailure(NotificationCategory category) {
    return category != null && category.requiresVisibleEscalationOnFinalFailure();
  }
}
