package com.company.alop.notification.domain.policy;

import com.company.alop.notification.api.enums.NotificationCategory;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.util.Objects;

/**
 * Timezone-aware quiet-hours policy (DOMAIN-SPEC section 20).
 * Default window is 22:00-08:00 in the tenant's configured timezone.
 */
public final class QuietHourPolicy {

  private final LocalTime start;
  private final LocalTime end;
  private final boolean allowTransactionalOverride;
  private final boolean allowLegalBypass;

  public QuietHourPolicy(
      LocalTime start,
      LocalTime end,
      boolean allowTransactionalOverride,
      boolean allowLegalBypass) {
    this.start = Objects.requireNonNull(start, "start must not be null");
    this.end = Objects.requireNonNull(end, "end must not be null");
    this.allowTransactionalOverride = allowTransactionalOverride;
    this.allowLegalBypass = allowLegalBypass;
  }

  public static QuietHourPolicy defaultPolicy() {
    return new QuietHourPolicy(LocalTime.of(22, 0), LocalTime.of(8, 0), false, true);
  }

  public static QuietHourPolicy fromCode(String policyCode) {
    if (policyCode == null || policyCode.isBlank() || "DEFAULT".equalsIgnoreCase(policyCode.trim())) {
      return defaultPolicy();
    }
    String norm = policyCode.trim().toUpperCase();
    return switch (norm) {
      case "BYPASS_LEGAL" -> new QuietHourPolicy(LocalTime.of(22, 0), LocalTime.of(8, 0), false, true);
      case "OVERRIDE_TRANSACTIONAL" -> new QuietHourPolicy(LocalTime.of(22, 0), LocalTime.of(8, 0), true, true);
      case "STRICT" -> new QuietHourPolicy(LocalTime.of(22, 0), LocalTime.of(8, 0), false, false);
      case "NONE" -> new QuietHourPolicy(LocalTime.MIDNIGHT, LocalTime.MIDNIGHT, true, true);
      default -> defaultPolicy();
    };
  }

  public boolean isWithinQuietHours(Instant now, ZoneId tenantZone) {
    Objects.requireNonNull(now, "now must not be null");
    Objects.requireNonNull(tenantZone, "tenantZone must not be null");
    if (start.equals(end)) {
      return false;
    }
    LocalTime localTime = ZonedDateTime.ofInstant(now, tenantZone).toLocalTime();
    if (start.isAfter(end)) {
      // Crosses midnight, e.g., 22:00 - 08:00
      return !localTime.isBefore(start) || localTime.isBefore(end);
    }
    return !localTime.isBefore(start) && localTime.isBefore(end);
  }

  public boolean shouldDefer(NotificationCategory category, Instant now, ZoneId tenantZone) {
    Objects.requireNonNull(category, "category must not be null");
    if (!isWithinQuietHours(now, tenantZone)) {
      return false;
    }
    return switch (category) {
      case MARKETING -> true;
      case TRANSACTIONAL -> !allowTransactionalOverride;
      case LEGAL -> !allowLegalBypass;
      case OPERATIONAL -> !allowLegalBypass;
    };
  }

  public Instant nextAllowedInstant(Instant now, ZoneId tenantZone) {
    if (!isWithinQuietHours(now, tenantZone)) {
      return now;
    }
    ZonedDateTime zdt = ZonedDateTime.ofInstant(now, tenantZone);
    ZonedDateTime candidate = zdt.toLocalDate().atTime(end).atZone(tenantZone);
    if (!candidate.isAfter(zdt)) {
      candidate = candidate.plusDays(1);
    }
    return candidate.toInstant();
  }
}
