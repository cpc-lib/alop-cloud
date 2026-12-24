package com.company.alop.notification.api.dto;

import com.company.alop.notification.api.enums.NotificationCategory;
import com.company.alop.notification.api.enums.NotificationChannel;
import com.company.alop.notification.api.enums.RecipientStrategy;
import java.util.List;
import java.util.Map;

/**
 * Cross-service request contract to enqueue a notification without passing raw PII.
 */
public record NotificationRequestDto(
    long tenantId,
    String businessType,
    long businessId,
    String ruleCode,
    String triggerKey,
    NotificationCategory category,
    RecipientStrategy recipientStrategy,
    List<NotificationChannel> channels,
    Long explicitRecipientRefId,
    Map<String, String> variables,
    String traceId) {

  public NotificationRequestDto {
    if (tenantId <= 0 || businessId <= 0) {
      throw new IllegalArgumentException("tenantId and businessId must be positive");
    }
    if (businessType == null || businessType.isBlank()) {
      throw new IllegalArgumentException("businessType must not be blank");
    }
    if (ruleCode == null || ruleCode.isBlank()) {
      throw new IllegalArgumentException("ruleCode must not be blank");
    }
    if (triggerKey == null || triggerKey.isBlank()) {
      throw new IllegalArgumentException("triggerKey must not be blank");
    }
    channels = channels == null ? List.of() : List.copyOf(channels);
    variables = variables == null ? Map.of() : Map.copyOf(variables);
  }
}
