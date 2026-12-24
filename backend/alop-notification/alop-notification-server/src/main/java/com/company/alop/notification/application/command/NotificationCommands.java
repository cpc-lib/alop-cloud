package com.company.alop.notification.application.command;

import com.company.alop.notification.api.enums.FallbackPolicy;
import com.company.alop.notification.api.enums.NotificationCategory;
import com.company.alop.notification.api.enums.NotificationChannel;
import com.company.alop.notification.api.enums.RecipientStrategy;
import java.util.List;
import java.util.Map;

/**
 * Application command records aligned with DOMAIN-SPEC section 5.
 */
public final class NotificationCommands {

  private NotificationCommands() {}

  public record CreateRuleCommand(
      long tenantId,
      String ruleCode,
      String businessEventType,
      NotificationCategory category,
      RecipientStrategy recipientStrategy,
      List<NotificationChannel> channels,
      FallbackPolicy fallbackPolicy,
      Integer priority,
      String quietHourPolicy) {}

  public record CreateTemplateVersionCommand(
      long tenantId,
      String templateCode,
      NotificationChannel channel,
      NotificationCategory category,
      String subjectTemplate,
      String bodyTemplate,
      String plainTextTemplate,
      String providerTemplateRef) {}

  public record RequestNotificationCommand(
      long tenantId,
      String messageNo,
      NotificationCategory category,
      String businessType,
      long businessId,
      String ruleCode,
      String triggerKey,
      String recipientRefType,
      Long recipientRefId,
      String dedupKey,
      Map<String, String> variables,
      String traceId) {}

  public record RetryDeliveryCommand(
      long tenantId,
      long deliveryId,
      String idempotencyKey,
      String operatorId) {}

  public record CancelPendingNotificationCommand(
      long tenantId,
      long notificationMessageId,
      String reason) {}

  public record UpdatePreferenceCommand(
      long tenantId,
      String subjectType,
      long subjectId,
      Boolean marketingEmailEnabled,
      Boolean marketingSmsEnabled,
      Boolean transactionalEmailEnabled,
      Boolean transactionalSmsEnabled,
      NotificationChannel preferredChannel) {}

  public record SuppressRecipientCommand(
      long tenantId,
      NotificationChannel channel,
      String addressHash,
      String reason) {}
}
