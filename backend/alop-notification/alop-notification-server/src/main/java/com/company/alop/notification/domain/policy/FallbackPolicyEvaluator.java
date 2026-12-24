package com.company.alop.notification.domain.policy;

import com.company.alop.notification.api.enums.FallbackPolicy;
import com.company.alop.notification.api.enums.NotificationChannel;
import com.company.alop.notification.domain.delivery.NotificationDeliveryStatus;
import java.util.Objects;
import java.util.Optional;

/**
 * Fallback channel evaluator enforcing DOMAIN-SPEC section 21:
 * fallback is permitted ONLY after explicit {@code FAILED} or {@code REJECTED}.
 * Never triggers fallback when the primary delivery is {@code UNKNOWN} / {@code resultUncertain}.
 */
public final class FallbackPolicyEvaluator {

  private FallbackPolicyEvaluator() {}

  public static Optional<NotificationChannel> nextFallbackChannel(
      FallbackPolicy policy,
      NotificationChannel primaryChannel,
      NotificationDeliveryStatus primaryStatus,
      boolean primaryResultUncertain) {
    Objects.requireNonNull(policy, "policy must not be null");
    Objects.requireNonNull(primaryChannel, "primaryChannel must not be null");
    Objects.requireNonNull(primaryStatus, "primaryStatus must not be null");
    if (primaryResultUncertain) {
      return Optional.empty();
    }
    if (primaryStatus != NotificationDeliveryStatus.FAILED
        && primaryStatus != NotificationDeliveryStatus.REJECTED) {
      return Optional.empty();
    }
    return switch (policy) {
      case SMS_THEN_EMAIL -> primaryChannel == NotificationChannel.SMS
          ? Optional.of(NotificationChannel.EMAIL)
          : Optional.empty();
      case EMAIL_THEN_SMS -> primaryChannel == NotificationChannel.EMAIL
          ? Optional.of(NotificationChannel.SMS)
          : Optional.empty();
      case NONE, PARALLEL_SMS_EMAIL -> Optional.empty();
    };
  }
}
