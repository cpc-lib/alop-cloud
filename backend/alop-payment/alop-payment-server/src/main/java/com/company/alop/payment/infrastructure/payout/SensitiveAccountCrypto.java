package com.company.alop.payment.infrastructure.payout;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.framework.common.error.ErrorDefinition;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Envelope AES-256-GCM encryption helper for sensitive payout account numbers.
 * Never hardcodes keys and fails closed (503) when ALOP_PAYOUT_ENVELOPE_KEY is missing or invalid.
 * Encrypted format: "enc:v1:" + Base64(12-byte IV || ciphertext+128-bit GCM tag).
 */
public final class SensitiveAccountCrypto {

  private static final String PREFIX = "enc:v1:";
  private static final int IV_LENGTH = 12;
  private static final int TAG_BITS = 128;
  private static final SecureRandom RANDOM = new SecureRandom();
  private static final ErrorDefinition KEY_NOT_CONFIGURED =
      new ErrorDefinition("PAYOUT_ENVELOPE_KEY_NOT_CONFIGURED", 503, false,
          "AES-256 envelope key is not configured for sensitive account encryption");

  private SensitiveAccountCrypto() {}

  public static String encrypt(String plaintext, String base64Key) {
    if (plaintext == null || plaintext.isBlank()) {
      return null;
    }
    SecretKeySpec key = decodeKey(base64Key);
    try {
      byte[] iv = new byte[IV_LENGTH];
      RANDOM.nextBytes(iv);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.ENCRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
      byte[] ct = cipher.doFinal(plaintext.trim().getBytes(StandardCharsets.UTF_8));
      ByteBuffer buf = ByteBuffer.allocate(IV_LENGTH + ct.length);
      buf.put(iv).put(ct);
      return PREFIX + Base64.getEncoder().encodeToString(buf.array());
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to encrypt sensitive account", ex);
    }
  }

  public static String decrypt(String encrypted, String base64Key) {
    if (encrypted == null || encrypted.isBlank()) {
      return null;
    }
    if (!encrypted.startsWith(PREFIX)) {
      throw new IllegalArgumentException("Unsupported ciphertext format");
    }
    SecretKeySpec key = decodeKey(base64Key);
    try {
      byte[] raw = Base64.getDecoder().decode(encrypted.substring(PREFIX.length()));
      ByteBuffer buf = ByteBuffer.wrap(raw);
      byte[] iv = new byte[IV_LENGTH];
      buf.get(iv);
      byte[] ct = new byte[buf.remaining()];
      buf.get(ct);
      Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
      cipher.init(Cipher.DECRYPT_MODE, key, new GCMParameterSpec(TAG_BITS, iv));
      return new String(cipher.doFinal(ct), StandardCharsets.UTF_8);
    } catch (Exception ex) {
      throw new IllegalStateException("Failed to decrypt sensitive account", ex);
    }
  }

  public static String mask(String raw) {
    if (raw == null || raw.isBlank()) {
      return null;
    }
    String trimmed = raw.trim();
    return trimmed.length() <= 4 ? "****" : "****" + trimmed.substring(trimmed.length() - 4);
  }

  private static SecretKeySpec decodeKey(String base64Key) {
    if (base64Key == null || base64Key.isBlank()) {
      throw new BusinessException(KEY_NOT_CONFIGURED);
    }
    try {
      byte[] keyBytes = Base64.getDecoder().decode(base64Key.trim());
      if (keyBytes.length != 32) {
        throw new BusinessException(KEY_NOT_CONFIGURED);
      }
      return new SecretKeySpec(keyBytes, "AES");
    } catch (IllegalArgumentException ex) {
      throw new BusinessException(KEY_NOT_CONFIGURED);
    }
  }
}
