package com.company.alop.notification.domain.model;

import com.company.alop.notification.api.enums.NotificationChannel;
import java.util.Objects;

/**
 * Tenant-level notification provider configuration storing only secret references,
 * never raw API keys or SMTP passwords (DOMAIN-SPEC section 17).
 */
public final class NotificationProviderConfig {

  public enum ProviderMode {
    PLATFORM_PROVIDER,
    TENANT_PROVIDER
  }

  private final long id;
  private final long tenantId;
  private final NotificationChannel channel;
  private final ProviderMode providerMode;
  private final String providerCode;
  private final String senderIdentity;
  private final String credentialRef;
  private final String callbackSecretRef;
  private final String status;
  private final int version;

  public NotificationProviderConfig(
      long id,
      long tenantId,
      NotificationChannel channel,
      ProviderMode providerMode,
      String providerCode,
      String senderIdentity,
      String credentialRef,
      String callbackSecretRef,
      String status,
      int version) {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    Objects.requireNonNull(channel, "channel must not be null");
    Objects.requireNonNull(providerMode, "providerMode must not be null");
    if (!channel.requiresExternalProvider()) {
      throw new IllegalArgumentException("Provider config only applies to external channels: " + channel);
    }
    if (credentialRef == null || !credentialRef.trim().startsWith("secret://")) {
      throw new IllegalArgumentException("credentialRef must use secret:// scheme");
    }
    if (credentialRef.trim().startsWith("secret://CHANGE_ME")) {
      throw new IllegalArgumentException("credentialRef must not use placeholder CHANGE_ME");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.channel = channel;
    this.providerMode = providerMode;
    this.providerCode = requireText(providerCode, "providerCode");
    this.senderIdentity = senderIdentity;
    this.credentialRef = credentialRef.trim();
    this.callbackSecretRef = callbackSecretRef;
    this.status = (status == null || status.isBlank()) ? "ACTIVE" : status.trim().toUpperCase();
    this.version = Math.max(0, version);
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public NotificationChannel channel() { return channel; }
  public ProviderMode providerMode() { return providerMode; }
  public String providerCode() { return providerCode; }
  public String senderIdentity() { return senderIdentity; }
  public String credentialRef() { return credentialRef; }
  public String callbackSecretRef() { return callbackSecretRef; }
  public String status() { return status; }
  public int version() { return version; }

  public boolean isActive() {
    return "ACTIVE".equals(status);
  }

  private static String requireText(String value, String field) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(field + " must not be blank");
    }
    return value.trim();
  }
}
