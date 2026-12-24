package com.company.alop.notification.domain.recipient;

import com.company.alop.notification.domain.dedup.NotificationDedupKey;
import java.util.Locale;

/**
 * Privacy-preserving address masking and HMAC/SHA-256 hashing helpers (DOMAIN-SPEC sections 18-19, 23).
 */
public final class AddressMasker {

  private AddressMasker() {}

  public static String maskPhone(String phone) {
    if (phone == null || phone.isBlank()) {
      return "****";
    }
    String trimmed = phone.trim();
    if (trimmed.length() <= 7) {
      return "****";
    }
    return trimmed.substring(0, 3) + "****" + trimmed.substring(trimmed.length() - 4);
  }

  public static String maskEmail(String email) {
    if (email == null || email.isBlank()) {
      return "****";
    }
    String trimmed = email.trim();
    int at = trimmed.indexOf('@');
    if (at <= 0 || at == trimmed.length() - 1) {
      return "****";
    }
    String local = trimmed.substring(0, at);
    String domain = trimmed.substring(at);
    if (local.length() <= 2) {
      return local.charAt(0) + "***" + domain;
    }
    return local.substring(0, 2) + "***" + local.substring(local.length() - 1) + domain;
  }

  public static String hashAddress(long tenantId, String channel, String rawAddress) {
    if (tenantId <= 0) {
      throw new IllegalArgumentException("tenantId must be positive");
    }
    if (channel == null || channel.isBlank()) {
      throw new IllegalArgumentException("channel must not be blank");
    }
    if (rawAddress == null || rawAddress.isBlank()) {
      throw new IllegalArgumentException("rawAddress must not be blank");
    }
    String normalized = tenantId + ":"
        + channel.trim().toUpperCase(Locale.ROOT) + ":"
        + rawAddress.trim().toLowerCase(Locale.ROOT);
    return NotificationDedupKey.sha256Hex(normalized);
  }
}
