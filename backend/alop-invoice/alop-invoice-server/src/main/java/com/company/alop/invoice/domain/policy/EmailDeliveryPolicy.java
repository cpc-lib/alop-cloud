package com.company.alop.invoice.domain.policy;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/** Pure domain policy for invoice email delivery validation, masking, and deduplication (V6.4). */
public final class EmailDeliveryPolicy {

  public static final int DEFAULT_MAX_RECIPIENTS = 10;
  private static final Set<String> ALLOWED_ROLES = Set.of("TO", "CC", "BCC");

  public static final ErrorDefinition RECIPIENTS_EMPTY =
      new ErrorDefinition("INVOICE_DELIVERY_RECIPIENTS_EMPTY", 422, false,
          "邮件接收人不能为空");
  public static final ErrorDefinition TOO_MANY_RECIPIENTS =
      new ErrorDefinition("INVOICE_DELIVERY_TOO_MANY_RECIPIENTS", 422, false,
          "邮件接收人数量超过租户上限");
  public static final ErrorDefinition INVALID_RECIPIENT_ROLE =
      new ErrorDefinition("INVOICE_DELIVERY_INVALID_ROLE", 422, false,
          "不支持的邮件接收人角色");
  public static final ErrorDefinition INVALID_EMAIL =
      new ErrorDefinition("INVOICE_DELIVERY_INVALID_EMAIL", 422, false,
          "邮件地址格式不合法");

  public record RecipientEntry(String role, String email) {}

  private EmailDeliveryPolicy() {}

  public static void validateRecipients(List<RecipientEntry> recipients, int maxRecipients) {
    if (recipients == null || recipients.isEmpty()) {
      throw new BusinessException(RECIPIENTS_EMPTY);
    }
    int limit = maxRecipients > 0 ? maxRecipients : DEFAULT_MAX_RECIPIENTS;
    if (recipients.size() > limit) {
      throw new BusinessException(TOO_MANY_RECIPIENTS);
    }
    for (RecipientEntry r : recipients) {
      String role = normalizeRole(r.role());
      if (!ALLOWED_ROLES.contains(role)) {
        throw new BusinessException(INVALID_RECIPIENT_ROLE);
      }
      if (!isValidEmail(r.email())) {
        throw new BusinessException(INVALID_EMAIL);
      }
    }
  }

  public static String normalizeRole(String role) {
    return (role == null || role.isBlank()) ? "TO" : role.trim().toUpperCase(Locale.ROOT);
  }

  public static boolean isValidEmail(String email) {
    if (email == null) {
      return false;
    }
    String trimmed = email.trim();
    int at = trimmed.indexOf('@');
    return at > 0 && at == trimmed.lastIndexOf('@') && trimmed.indexOf('.', at) > at + 1
        && !trimmed.contains(" ") && trimmed.length() <= 254;
  }

  /** Masks email for API responses and logs (e.g. {@code alice@example.com -> a***@example.com}). */
  public static String maskEmail(String email) {
    if (email == null || email.isBlank()) {
      return "***";
    }
    String trimmed = email.trim();
    int at = trimmed.indexOf('@');
    if (at <= 0) {
      return "***";
    }
    String local = trimmed.substring(0, at);
    String domain = trimmed.substring(at);
    return local.charAt(0) + "***" + domain;
  }

  public static String computeRecipientSetHash(List<RecipientEntry> recipients) {
    String canonical = recipients.stream()
        .map(r -> normalizeRole(r.role()) + ":" + r.email().trim().toLowerCase(Locale.ROOT))
        .sorted()
        .reduce((a, b) -> a + "," + b)
        .orElse("");
    return sha256Hex(canonical);
  }

  /** Auto-delivery dedup key per EMAIL-DELIVERY-SPEC section 12. */
  public static String autoDeliveryDedupKey(long tenantId, long invoiceId, String recipientSetHash) {
    return tenantId + "|" + invoiceId + "|EMAIL_AUTO_AFTER_ISSUE|" + recipientSetHash;
  }

  public static String sha256Hex(String input) {
    try {
      MessageDigest md = MessageDigest.getInstance("SHA-256");
      return HexFormat.of().formatHex(md.digest(input.getBytes(StandardCharsets.UTF_8)));
    } catch (NoSuchAlgorithmException ex) {
      throw new IllegalStateException("SHA-256 unavailable", ex);
    }
  }
}
