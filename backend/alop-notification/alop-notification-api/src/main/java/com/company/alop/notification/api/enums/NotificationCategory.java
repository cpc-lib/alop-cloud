package com.company.alop.notification.api.enums;

/**
 * Notification business categories governing unsubscribe, quiet hours, and closure rules.
 */
public enum NotificationCategory {
  MARKETING,
  TRANSACTIONAL,
  LEGAL,
  OPERATIONAL;

  public boolean requiresVisibleEscalationOnFinalFailure() {
    return this == TRANSACTIONAL || this == LEGAL;
  }

  public boolean allowsMarketingUnsubscribe() {
    return this == MARKETING;
  }
}
