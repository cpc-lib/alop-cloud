package com.company.alop.notification.domain.dedup;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;

/**
 * Canonical deduplication key builder for logical messages and channel deliveries
 * (DOMAIN-SPEC section 13). Never embeds raw phone numbers or email addresses.
 */
public final class NotificationDedupKey {

  private NotificationDedupKey() {}

  /**
   * Logical notification dedup key:
   * {@code tenantId:businessType:businessId:ruleCode:triggerKey:recipientRef}
   */
  public static String forMessage(
      long tenantId,
      String businessType,
      long businessId,
      String ruleCode,
      String triggerKey,
      String recipientRef) {
    if (tenantId <= 0 || businessId <= 0) {
      throw new IllegalArgumentException("tenantId and businessId must be positive");
    }
    return tenantId + ":" + requireText(businessType, "businessType")
        + ":" + businessId
        + ":" + requireText(ruleCode, "ruleCode")
        + ":" + requireText(triggerKey, "triggerKey")
        + ":" + requireText(recipientRef, "recipientRef");
  }

  /**
   * Channel delivery dedup key:
   * {@code notificationMessageId:channel:recipientAddressHash:templateVersion}
   */
  public static String forDelivery(
      long notificationMessageId,
      String channel,
      String recipientAddressHash,
      int templateVersion) {
    if (notificationMessageId <= 0 || templateVersion <= 0) {
      throw new IllegalArgumentException("notificationMessageId and templateVersion must be positive");
    }
    return notificationMessageId + ":"
        + requireText(channel, "channel").toUpperCase() + ":"
        + requireText(recipientAddressHash, "recipientAddressHash") + ":"
        + templateVersion;
  }

  /**
   * Computes a deterministic lowercase hex SHA-256 hash of the supplied key material.
   */
  public static String sha256Hex(String input) {
    requireText(input, "input");
    try {
      byte[] digest = MessageDigest.getInstance("SHA-256")
          .digest(input.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(digest);
    } catch (Exception ex) {
      throw new IllegalStateException("SHA-256 algorithm unavailable", ex);
    }
  }

  private static String requireText(String value, String field) {
    if (value == null || value.isBlank()) {
      throw new IllegalArgumentException(field + " must not be blank");
    }
    return value.trim();
  }
}
