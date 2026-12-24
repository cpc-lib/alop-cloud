package com.company.alop.notification.api.enums;

/**
 * Supported and reserved notification delivery channels (DOMAIN-SPEC section 2).
 */
public enum NotificationChannel {
  IN_APP,
  SMS,
  EMAIL,
  WECHAT_MINI_PROGRAM,
  ENTERPRISE_WECHAT,
  WEBHOOK;

  public boolean isCoreChannel() {
    return this == IN_APP || this == SMS || this == EMAIL;
  }

  public boolean requiresExternalProvider() {
    return this == SMS || this == EMAIL;
  }
}
