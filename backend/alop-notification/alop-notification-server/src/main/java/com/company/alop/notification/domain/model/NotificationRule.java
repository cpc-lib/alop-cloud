package com.company.alop.notification.domain.model;

import com.company.alop.notification.api.enums.FallbackPolicy;
import com.company.alop.notification.api.enums.NotificationCategory;
import com.company.alop.notification.api.enums.NotificationChannel;
import com.company.alop.notification.api.enums.RecipientStrategy;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * Aggregate root mapping business event types to notification dispatch rules (DOMAIN-SPEC section 10).
 */
public final class NotificationRule {

  private final long id;
  private final long tenantId;
  private final String ruleCode;
  private final String businessEventType;
  private final NotificationCategory category;
  private final RecipientStrategy recipientStrategy;
  private final List<NotificationChannel> channels;
  private final Map<NotificationChannel, String> templateCodeByChannel;
  private final FallbackPolicy fallbackPolicy;
  private final String quietHourPolicy;
  private final int priority;
  private String status;
  private int version;

  public NotificationRule(
      long id,
      long tenantId,
      String ruleCode,
      String businessEventType,
      NotificationCategory category,
      RecipientStrategy recipientStrategy,
      List<NotificationChannel> channels,
      Map<NotificationChannel, String> templateCodeByChannel,
      FallbackPolicy fallbackPolicy,
      String quietHourPolicy,
      int priority,
      String status,
      int version) {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    if (channels == null || channels.isEmpty()) {
      throw new IllegalArgumentException("at least one channel is required");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.ruleCode = requireText(ruleCode, "ruleCode");
    this.businessEventType = requireText(businessEventType, "businessEventType");
    this.category = Objects.requireNonNull(category, "category must not be null");
    this.recipientStrategy = Objects.requireNonNull(recipientStrategy, "recipientStrategy must not be null");
    this.channels = List.copyOf(channels);
    this.templateCodeByChannel = templateCodeByChannel == null ? Map.of() : Map.copyOf(templateCodeByChannel);
    this.fallbackPolicy = fallbackPolicy == null ? FallbackPolicy.NONE : fallbackPolicy;
    this.quietHourPolicy = (quietHourPolicy == null || quietHourPolicy.isBlank()) ? "DEFAULT" : quietHourPolicy.trim();
    this.priority = priority;
    this.status = (status == null || status.isBlank()) ? "ACTIVE" : status.trim().toUpperCase();
    this.version = Math.max(0, version);
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String ruleCode() { return ruleCode; }
  public String businessEventType() { return businessEventType; }
  public NotificationCategory category() { return category; }
  public RecipientStrategy recipientStrategy() { return recipientStrategy; }
  public List<NotificationChannel> channels() { return channels; }
  public Map<NotificationChannel, String> templateCodeByChannel() { return templateCodeByChannel; }
  public FallbackPolicy fallbackPolicy() { return fallbackPolicy; }
  public String quietHourPolicy() { return quietHourPolicy; }
  public int priority() { return priority; }
  public String status() { return status; }
  public int version() { return version; }

  public boolean isActive() {
    return "ACTIVE".equals(status);
  }

  public void enable() {
    this.status = "ACTIVE";
    this.version++;
  }

  public void disable() {
    this.status = "DISABLED";
    this.version++;
  }

  private static String requireText(String value, String field) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(field + " must not be blank");
    }
    return value.trim();
  }
}
