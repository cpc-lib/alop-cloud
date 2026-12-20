package com.company.alop.iam.application.service;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Objects;
import javax.crypto.Cipher;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Encrypts and decrypts RSA private key bytes using AES-256-GCM with an externally supplied master key.
 */
public class AesGcmPrivateKeyCipher implements KeyEncryptionPort {

  private static final String TRANSFORMATION = "AES/GCM/NoPadding";
  private static final int KEY_BYTES = 32;
  private static final int IV_BYTES = 12;
  private static final int TAG_BITS = 128;

  private final SecretKey masterKey;
  private final SecureRandom secureRandom = new SecureRandom();

  public AesGcmPrivateKeyCipher(String base64MasterKey) {
    if (base64MasterKey == null || base64MasterKey.isBlank()) {
      throw new IllegalArgumentException("ALOP_IAM_KEY_ENCRYPTION_KEY must be configured (32-byte Base64)");
    }
    byte[] raw;
    try {
      raw = Base64.getDecoder().decode(base64MasterKey.trim());
    } catch (IllegalArgumentException ex) {
      throw new IllegalArgumentException("ALOP_IAM_KEY_ENCRYPTION_KEY must be valid Base64", ex);
    }
    if (raw.length != KEY_BYTES) {
      throw new IllegalArgumentException("ALOP_IAM_KEY_ENCRYPTION_KEY must decode to exactly 32 bytes (AES-256)");
    }
    this.masterKey = new SecretKeySpec(raw, "AES");
  }

  @Override
  public String providerId() {
    return "local-aes-gcm";
  }

  @Override
  public String encrypt(byte[] privateKeyPkcs8, String kid, String algorithm) {
    Objects.requireNonNull(privateKeyPkcs8, "privateKeyPkcs8 must not be null");
    byte[] iv = new byte[IV_BYTES];
    secureRandom.nextBytes(iv);
    try {
      Cipher cipher = Cipher.getInstance(TRANSFORMATION);
      cipher.init(Cipher.ENCRYPT_MODE, masterKey, new GCMParameterSpec(TAG_BITS, iv));
      cipher.updateAAD(aad(kid, algorithm));
      byte[] ciphertext = cipher.doFinal(privateKeyPkcs8);
      byte[] combined = new byte[IV_BYTES + ciphertext.length];
      System.arraycopy(iv, 0, combined, 0, IV_BYTES);
      System.arraycopy(ciphertext, 0, combined, IV_BYTES, ciphertext.length);
      return Base64.getEncoder().encodeToString(combined);
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("Failed to encrypt RSA private key", ex);
    }
  }

  @Override
  public byte[] decrypt(String encodedCiphertext, String kid, String algorithm) {
    if (encodedCiphertext == null || encodedCiphertext.isBlank()) {
      throw new IllegalStateException("Encrypted private key payload is empty");
    }
    byte[] combined;
    try {
      combined = Base64.getDecoder().decode(encodedCiphertext.trim());
    } catch (IllegalArgumentException ex) {
      throw new IllegalStateException("Encrypted private key payload is not valid Base64", ex);
    }
    if (combined.length <= IV_BYTES + (TAG_BITS / 8)) {
      throw new IllegalStateException("Encrypted private key payload is truncated");
    }
    byte[] iv = new byte[IV_BYTES];
    byte[] ciphertext = new byte[combined.length - IV_BYTES];
    System.arraycopy(combined, 0, iv, 0, IV_BYTES);
    System.arraycopy(combined, IV_BYTES, ciphertext, 0, ciphertext.length);
    try {
      Cipher cipher = Cipher.getInstance(TRANSFORMATION);
      cipher.init(Cipher.DECRYPT_MODE, masterKey, new GCMParameterSpec(TAG_BITS, iv));
      cipher.updateAAD(aad(kid, algorithm));
      return cipher.doFinal(ciphertext);
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("Failed to decrypt RSA private key (master key mismatch or tampered ciphertext)", ex);
    }
  }

  private static byte[] aad(String kid, String algorithm) {
    if (kid == null || kid.isBlank() || algorithm == null || algorithm.isBlank()) {
      throw new IllegalArgumentException("kid and algorithm must not be blank");
    }
    return (kid + ":" + algorithm).getBytes(StandardCharsets.UTF_8);
  }
}
