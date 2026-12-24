package com.company.alop.notification.domain.preference;

import com.company.alop.notification.api.enums.NotificationCategory;
import com.company.alop.notification.api.enums.NotificationChannel;
import java.util.Objects;

/**
 * Customer or employee notification preference aggregate (DOMAIN-SPEC section 9).
 * MARKETING respects unsubscribe strictly; TRANSACTIONAL and LEGAL are unaffected by marketing opt-out.
 */
public final class RecipientPreference {

  private final long tenantId;
  private final String subjectType;
  private final long subjectId;
  private final boolean marketingEmailEnabled;
  private final boolean marketingSmsEnabled;
  private final boolean transactionalEmailEnabled;
  private final boolean transactionalSmsEnabled;
  private final NotificationChannel preferredChannel;
  private final int version;

  public RecipientPreference(
      long tenantId,
      String subjectType,
      long subjectId,
      boolean marketingEmailEnabled,
      boolean marketingSmsEnabled,
      boolean transactionalEmailEnabled,
      boolean transactionalSmsEnabled,
      NotificationChannel preferredChannel,
      int version) {
    if (tenantId <= 0 || subjectId <= 0) {
      throw new IllegalArgumentException("tenantId and subjectId must be positive");
    }
    if (subjectType == null || subjectType.isBlank()) {
      throw new IllegalArgumentException("subjectType must not be blank");
    }
    this.tenantId = tenantId;
    this.subjectType = subjectType.trim().toUpperCase();
    this.subjectId = subjectId;
    this.marketingEmailEnabled = marketingEmailEnabled;
    this.marketingSmsEnabled = marketingSmsEnabled;
    this.transactionalEmailEnabled = transactionalEmailEnabled;
    this.transactionalSmsEnabled = transactionalSmsEnabled;
    this.preferredChannel = preferredChannel == null ? NotificationChannel.EMAIL : preferredChannel;
    this.version = Math.max(0, version);
  }

  public static RecipientPreference defaults(long tenantId, String subjectType, long subjectId) {
    return new RecipientPreference(
        tenantId, subjectType, subjectId, true, true, true, true, NotificationChannel.EMAIL, 0);
  }

  public boolean isAllowed(NotificationCategory category, NotificationChannel channel) {
    Objects.requireNonNull(category, "category must not be null");
    Objects.requireNonNull(channel, "channel must not be null");
    if (category == NotificationCategory.LEGAL || category == NotificationCategory.OPERATIONAL) {
      return true;
    }
    if (category == NotificationCategory.MARKETING) {
      return switch (channel) {
        case EMAIL -> marketingEmailEnabled;
        case SMS -> marketingSmsEnabled;
        default -> true;
      };
    }
    // TRANSACTIONAL notifications are never blocked by marketing opt-out,
    // and only check transactional channel preference when explicitly opted out.
    return switch (channel) {
      case EMAIL -> transactionalEmailEnabled;
      case SMS -> transactionalSmsEnabled;
      default -> true;
    };
  }

  public long tenantId() { return tenantId; }
  public String subjectType() { return subjectType; }
  public long subjectId() { return subjectId; }
  public boolean marketingEmailEnabled() { return marketingEmailEnabled; }
  public boolean marketingSmsEnabled() { return marketingSmsEnabled; }
  public boolean transactionalEmailEnabled() { return transactionalEmailEnabled; }
  public boolean transactionalSmsEnabled() { return transactionalSmsEnabled; }
  public NotificationChannel preferredChannel() { return preferredChannel; }
  public int version() { return version; }
}
