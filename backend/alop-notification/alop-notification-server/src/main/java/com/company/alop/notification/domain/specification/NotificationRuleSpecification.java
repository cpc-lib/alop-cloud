package com.company.alop.notification.domain.specification;

import com.company.alop.notification.domain.model.NotificationRule;

/**
 * Specification validating whether a notification rule matches a given tenant and business event.
 */
public final class NotificationRuleSpecification {

  private NotificationRuleSpecification() {}

  public static boolean isSatisfiedBy(NotificationRule rule, long tenantId, String businessEventType) {
    if (rule == null || tenantId <= 0 || businessEventType == null || businessEventType.isBlank()) {
      return false;
    }
    return rule.tenantId() == tenantId
        && rule.isActive()
        && rule.businessEventType().equals(businessEventType.trim());
  }
}
