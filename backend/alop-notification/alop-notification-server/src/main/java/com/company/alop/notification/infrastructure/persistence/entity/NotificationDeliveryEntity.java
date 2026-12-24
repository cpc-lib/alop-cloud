package com.company.alop.notification.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/**
 * Persistence entity mirroring {@code notification_delivery}.
 */
public final class NotificationDeliveryEntity {
  public long id;
  public long tenantId;
  public long notificationMessageId;
  public String channel;
  public String templateCode;
  public int templateVersion;
  public String providerCode;
  public String providerMessageId;
  public String status;
  public int retryCount;
  public int version;
  public LocalDateTime nextRetryAt;
  public LocalDateTime deliveredAt;
  public LocalDateTime updatedAt;
}
