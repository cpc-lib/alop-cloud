package com.company.alop.notification.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/**
 * Persistence entity mirroring {@code notification_recipient_preference}.
 */
public final class NotificationPreferenceEntity {
  public long id;
  public long tenantId;
  public String subjectType;
  public long subjectId;
  public boolean marketingEmailEnabled;
  public boolean marketingSmsEnabled;
  public boolean transactionalEmailEnabled;
  public boolean transactionalSmsEnabled;
  public String preferredChannel;
  public int version;
  public LocalDateTime updatedAt;
}
