package com.company.alop.notification.api.enums;

/**
 * Multi-channel fallback strategies (DOMAIN-SPEC section 21).
 */
public enum FallbackPolicy {
  NONE,
  SMS_THEN_EMAIL,
  EMAIL_THEN_SMS,
  PARALLEL_SMS_EMAIL
}
