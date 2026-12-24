package com.company.alop.notification.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/**
 * Persistence entity mirroring {@code notification_rule}.
 */
public final class NotificationRuleEntity {
  public long id;
  public long tenantId;
  public String ruleCode;
  public String businessEventType;
  public String category;
  public String recipientStrategy;
  public String channelJson;
  public String fallbackPolicy;
  public String quietHourPolicy;
  public int priority;
  public String status;
  public int version;
  public LocalDateTime createdAt;
  public LocalDateTime updatedAt;
}
