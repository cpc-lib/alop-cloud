package com.company.alop.notification.application.query;

import java.util.Map;

/**
 * Application query records aligned with DOMAIN-SPEC section 6.
 */
public final class NotificationQueries {

  private NotificationQueries() {}

  public record GetMessageQuery(long tenantId, long notificationMessageId) {}

  public record ListDeliveriesQuery(
      long tenantId,
      String status,
      String channel,
      String businessType,
      Long businessId) {}

  public record ListFailedDeliveriesQuery(long tenantId, String channel) {}

  public record GetPreferenceQuery(long tenantId, String subjectType, long subjectId) {}

  public record PreviewTemplateQuery(
      long tenantId,
      String templateCode,
      String channel,
      Map<String, Object> variables) {}

  public record GetRuleQuery(long tenantId, String ruleCode) {}
}
