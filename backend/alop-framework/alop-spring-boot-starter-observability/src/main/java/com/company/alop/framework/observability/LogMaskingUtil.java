package com.company.alop.framework.observability;

import java.util.regex.Pattern;

/**
 * Masks sensitive PII and credentials before log messages reach ELK/Kibana.
 * Covers phone numbers, email addresses, JWT/Bearer tokens, callback signatures,
 * and common secret key-value patterns.
 */
public final class LogMaskingUtil {

  private static final Pattern BEARER_PATTERN =
      Pattern.compile("(?i)(Bearer\\s+)[A-Za-z0-9\\-._~+/]+=*");
  private static final Pattern SIGNATURE_HEADER_PATTERN =
      Pattern.compile("(?i)(X-Callback-Signature[\"'\\s:=]+)[A-Za-z0-9\\-._~+/=]+");
  private static final Pattern SECRET_KV_PATTERN =
      Pattern.compile("(?i)((?:password|secret|privateKey|apiKey|accessToken|refreshToken)[\"'\\s:=]+)[^\"',\\s}&]+");
  private static final Pattern EMAIL_PATTERN =
      Pattern.compile("([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*(@[A-Za-z0-9.-]+\\.[A-Za-z]{2,})");
  private static final Pattern CN_MOBILE_PATTERN =
      Pattern.compile("(?<!\\d)(1[3-9]\\d)\\d{4}(\\d{4})(?!\\d)");
  private static final Pattern CN_ID_CARD_PATTERN =
      Pattern.compile("(?<!\\d)(\\d{4})\\d{10}(\\d{3}[0-9Xx])(?!\\d)");

  private LogMaskingUtil() {}

  /** Masks recognized PII and credential patterns in free-form log text. */
  public static String mask(String raw) {
    if (raw == null || raw.isEmpty()) {
      return raw;
    }
    String masked = BEARER_PATTERN.matcher(raw).replaceAll("$1***");
    masked = SIGNATURE_HEADER_PATTERN.matcher(masked).replaceAll("$1***");
    masked = SECRET_KV_PATTERN.matcher(masked).replaceAll("$1***");
    masked = EMAIL_PATTERN.matcher(masked).replaceAll("$1***$2");
    masked = CN_ID_CARD_PATTERN.matcher(masked).replaceAll("$1**********$2");
    masked = CN_MOBILE_PATTERN.matcher(masked).replaceAll("$1****$2");
    return masked;
  }
}
