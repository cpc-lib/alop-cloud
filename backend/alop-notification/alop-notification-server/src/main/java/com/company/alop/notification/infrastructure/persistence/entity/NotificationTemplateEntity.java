package com.company.alop.notification.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/**
 * Persistence entity mirroring {@code notification_template}.
 */
public final class NotificationTemplateEntity {
  public long id;
  public long tenantId;
  public String templateCode;
  public String channel;
  public String category;
  public int versionNo;
  public String subjectTemplate;
  public String bodyTemplate;
  public String plainTextTemplate;
  public String providerTemplateRef;
  public String status;
  public LocalDateTime createdAt;
}
