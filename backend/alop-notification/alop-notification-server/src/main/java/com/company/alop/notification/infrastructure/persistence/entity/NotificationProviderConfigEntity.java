package com.company.alop.notification.infrastructure.persistence.entity;

import java.time.LocalDateTime;

/**
 * Persistence entity mirroring {@code notification_provider_config} (credentialRef only).
 */
public final class NotificationProviderConfigEntity {
  public long id;
  public long tenantId;
  public String channel;
  public String providerMode;
  public String providerCode;
  public String senderIdentity;
  public String credentialRef;
  public String callbackSecretRef;
  public String status;
  public int version;
  public LocalDateTime createdAt;
  public LocalDateTime updatedAt;
}
