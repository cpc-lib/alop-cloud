package com.company.alop.iam.application.service;

import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Locale;
import java.util.Objects;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pure-JDK RFC 6238 TOTP ({@code HmacSHA1}, 6 digits, 30s step) utility for MFA enrollment and
 * constant-time step-up verification (ISSUE-018). Zero external dependencies.
 */
public final class TotpVerifier {

  public static final int DIGITS = 6;
  public static final long STEP_SECONDS = 30L;
  public static final int MAX_WINDOW_STEPS = 2;

  private static final String BASE32_ALPHABET = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";
  private static final int[] MOD_POW_10 = {1, 10, 100, 1_000, 10_000, 100_000, 1_000_000};
  private static final SecureRandom RANDOM = new SecureRandom();

  private TotpVerifier() {
  }

  /** Generates a 160-bit (20-byte) Base32 secret suitable for authenticator apps. */
  public static String generateBase32Secret() {
    byte[] raw = new byte[20];
    RANDOM.nextBytes(raw);
    return encodeBase32(raw);
  }

  /** Computes the 6-digit RFC 6238 TOTP code at {@code instant}. */
  public static String generateCode(String base32Secret, Instant instant) {
    Objects.requireNonNull(instant, "instant must not be null");
    byte[] key = decodeBase32(base32Secret);
    long counter = Math.floorDiv(instant.getEpochSecond(), STEP_SECONDS);
    return hotp(key, counter);
  }

  /**
   * Constant-time TOTP verification across {@code [-window, +window]} time steps
   * (clamped to {@code 0..2}).
   */
  public static boolean verify(String base32Secret, String code, Instant instant, int allowedWindowSteps) {
    if (base32Secret == null || base32Secret.isBlank() || code == null || instant == null) {
      return false;
    }
    String cleanCode = code.trim();
    if (cleanCode.length() != DIGITS || !cleanCode.chars().allMatch(ch -> ch >= '0' && ch <= '9')) {
      return false;
    }
    byte[] key;
    try {
      key = decodeBase32(base32Secret);
    } catch (IllegalArgumentException ex) {
      return false;
    }
    long baseCounter = Math.floorDiv(instant.getEpochSecond(), STEP_SECONDS);
    int window = Math.max(0, Math.min(allowedWindowSteps, MAX_WINDOW_STEPS));
    byte[] actualBytes = cleanCode.getBytes(StandardCharsets.UTF_8);
    boolean matched = false;
    for (int offset = -window; offset <= window; offset++) {
      String candidate = hotp(key, baseCounter + offset);
      if (MessageDigest.isEqual(candidate.getBytes(StandardCharsets.UTF_8), actualBytes)) {
        matched = true;
      }
    }
    return matched;
  }

  private static String hotp(byte[] key, long counter) {
    byte[] msg = ByteBuffer.allocate(8).putLong(counter).array();
    byte[] hash;
    try {
      Mac mac = Mac.getInstance("HmacSHA1");
      mac.init(new SecretKeySpec(key, "HmacSHA1"));
      hash = mac.doFinal(msg);
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("HmacSHA1 unavailable", ex);
    }
    int offset = hash[hash.length - 1] & 0x0F;
    int binary = ((hash[offset] & 0x7F) << 24)
        | ((hash[offset + 1] & 0xFF) << 16)
        | ((hash[offset + 2] & 0xFF) << 8)
        | (hash[offset + 3] & 0xFF);
    int otp = binary % MOD_POW_10[DIGITS];
    return String.format(Locale.ROOT, "%0" + DIGITS + "d", otp);
  }

  static String encodeBase32(byte[] data) {
    StringBuilder out = new StringBuilder((data.length * 8 + 4) / 5);
    int buffer = 0;
    int bitsLeft = 0;
    for (byte b : data) {
      buffer = (buffer << 8) | (b & 0xFF);
      bitsLeft += 8;
      while (bitsLeft >= 5) {
        out.append(BASE32_ALPHABET.charAt((buffer >> (bitsLeft - 5)) & 0x1F));
        bitsLeft -= 5;
      }
    }
    if (bitsLeft > 0) {
      out.append(BASE32_ALPHABET.charAt((buffer << (5 - bitsLeft)) & 0x1F));
    }
    return out.toString();
  }

  static byte[] decodeBase32(String raw) {
    if (raw == null) {
      throw new IllegalArgumentException("Base32 secret is required");
    }
    String normalized = raw.trim().replace(" ", "").replace("-", "").replace("=", "").toUpperCase(Locale.ROOT);
    if (normalized.isEmpty()) {
      throw new IllegalArgumentException("Base32 secret is empty");
    }
    byte[] out = new byte[(normalized.length() * 5) / 8];
    int buffer = 0;
    int bitsLeft = 0;
    int index = 0;
    for (int i = 0; i < normalized.length(); i++) {
      int val = BASE32_ALPHABET.indexOf(normalized.charAt(i));
      if (val < 0) {
        throw new IllegalArgumentException("Invalid Base32 character");
      }
      buffer = (buffer << 5) | val;
      bitsLeft += 5;
      if (bitsLeft >= 8) {
        out[index++] = (byte) ((buffer >> (bitsLeft - 8)) & 0xFF);
        bitsLeft -= 8;
      }
    }
    return out;
  }
}
