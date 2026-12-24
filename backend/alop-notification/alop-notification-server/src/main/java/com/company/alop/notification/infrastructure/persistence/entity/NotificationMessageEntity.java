package com.company.alop.notification.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/**
 * Persistence entity mirroring {@code notification_message}.
 */
public final class NotificationMessageEntity {
  public long id;
  public long tenantId;
  public String messageNo;
  public String category;
  public String businessType;
  public long businessId;
  public String businessEventId;
  public String ruleCode;
  public String triggerKey;
  public String recipientRefType;
  public Long recipientRefId;
  public String status;
  public int priority;
  public String dedupKey;
  public String traceId;
  public LocalDateTime createdAt;
  public LocalDateTime updatedAt;
}
