package com.company.alop.notification.domain.service;

import com.company.alop.notification.api.enums.NotificationCategory;
import com.company.alop.notification.api.enums.NotificationChannel;
import com.company.alop.notification.domain.policy.QuietHourPolicy;
import com.company.alop.notification.domain.preference.RecipientPreference;
import com.company.alop.notification.domain.preference.RecipientSuppression;
import java.time.Instant;
import java.time.ZoneId;
import java.util.Objects;

/**
 * Pure domain service evaluating whether a delivery should proceed, defer for quiet hours,
 * or be suppressed based on recipient preferences and suppression lists.
 */
public final class NotificationDispatchPolicyService {

  public enum Decision {
    SEND,
    DEFER_QUIET_HOURS,
    SUPPRESS
  }

  public Decision evaluate(
      NotificationCategory category,
      NotificationChannel channel,
      RecipientPreference preference,
      RecipientSuppression suppression,
      QuietHourPolicy quietHourPolicy,
      Instant now,
      ZoneId tenantZone) {
    Objects.requireNonNull(category, "category must not be null");
    Objects.requireNonNull(channel, "channel must not be null");
    Objects.requireNonNull(now, "now must not be null");
    Objects.requireNonNull(tenantZone, "tenantZone must not be null");

    if (suppression != null && suppression.isEffectiveAt(now)) {
      if (category == NotificationCategory.MARKETING || "BOUNCED".equalsIgnoreCase(suppression.reason())) {
        return Decision.SUPPRESS;
      }
    }
    if (preference != null && !preference.isAllowed(category, channel)) {
      return Decision.SUPPRESS;
    }
    if (quietHourPolicy != null && quietHourPolicy.shouldDefer(category, now, tenantZone)) {
      return Decision.DEFER_QUIET_HOURS;
    }
    return Decision.SEND;
  }
}
