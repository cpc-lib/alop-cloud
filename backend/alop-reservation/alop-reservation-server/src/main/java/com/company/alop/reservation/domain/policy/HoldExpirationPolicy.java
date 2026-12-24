package com.company.alop.reservation.domain.policy;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * Tenant-configurable hold expiration and reminder lead-time policy.
 * Per V6.4 spec, default reminder lead time is T-15 minutes before {@code hold_expire_at}.
 */
public record HoldExpirationPolicy(Duration holdDuration, Duration reminderLeadTime) {

  public static final Duration DEFAULT_HOLD_DURATION = Duration.ofHours(2);
  public static final Duration DEFAULT_REMINDER_LEAD_TIME = Duration.ofMinutes(15);

  public HoldExpirationPolicy {
    Objects.requireNonNull(holdDuration, "holdDuration must not be null");
    Objects.requireNonNull(reminderLeadTime, "reminderLeadTime must not be null");
    if (holdDuration.isZero() || holdDuration.isNegative()) {
      throw new IllegalArgumentException("holdDuration must be positive");
    }
    if (reminderLeadTime.isNegative()) {
      throw new IllegalArgumentException("reminderLeadTime must not be negative");
    }
    if (reminderLeadTime.compareTo(holdDuration) >= 0) {
      throw new IllegalArgumentException("reminderLeadTime must be shorter than holdDuration");
    }
  }

  public static HoldExpirationPolicy defaultPolicy() {
    return new HoldExpirationPolicy(DEFAULT_HOLD_DURATION, DEFAULT_REMINDER_LEAD_TIME);
  }

  public Instant calculateExpiry(Instant createdAt) {
    Objects.requireNonNull(createdAt, "createdAt must not be null");
    return createdAt.plus(holdDuration);
  }

  public Instant calculateReminderAt(Instant holdExpireAt) {
    Objects.requireNonNull(holdExpireAt, "holdExpireAt must not be null");
    return holdExpireAt.minus(reminderLeadTime);
  }

  public boolean isExpired(Instant holdExpireAt, Instant now) {
    Objects.requireNonNull(holdExpireAt, "holdExpireAt must not be null");
    Objects.requireNonNull(now, "now must not be null");
    return !holdExpireAt.isAfter(now);
  }

  public boolean isReminderDue(Instant holdExpireAt, Instant now) {
    Objects.requireNonNull(holdExpireAt, "holdExpireAt must not be null");
    Objects.requireNonNull(now, "now must not be null");
    Instant reminderAt = calculateReminderAt(holdExpireAt);
    return !now.isBefore(reminderAt) && holdExpireAt.isAfter(now);
  }

  /** Stable trigger key preventing duplicate {@code asset.reservation.expiring.v1} emissions. */
  public String reminderTriggerKey(long tenantId, long reservationId, Instant holdExpireAt) {
    if (tenantId <= 0 || reservationId <= 0) {
      throw new IllegalArgumentException("tenantId and reservationId must be positive");
    }
    Objects.requireNonNull(holdExpireAt, "holdExpireAt must not be null");
    return "reservation-expiring:" + tenantId + ":" + reservationId + ":" + holdExpireAt.toEpochMilli();
  }
}
