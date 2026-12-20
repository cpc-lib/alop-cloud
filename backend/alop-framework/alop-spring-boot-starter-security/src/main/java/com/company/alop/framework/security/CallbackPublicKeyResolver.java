package com.company.alop.framework.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Pure-JDK RSA2 ({@code SHA256withRSA}) public-key resolver for asymmetric payment webhooks
 * (WeChat Pay v3 / Alipay RSA2). Supports {@code X-Callback-Key-Id} lookup (no cross-key fallback)
 * and {@code activePublicKey} + {@code previousPublicKey} rotation.
 */
public final class CallbackPublicKeyResolver {

  private final PublicKey activeKey;
  private final PublicKey previousKey;
  private final Map<String, PublicKey> keyPublicKeys;

  public CallbackPublicKeyResolver(String activePublicKey) {
    this(activePublicKey, "", Map.of());
  }

  public CallbackPublicKeyResolver(
      String activePublicKey, String previousPublicKey, Map<String, String> keyPublicKeys) {
    this.activeKey = parseOptionalRsaPublicKey(activePublicKey);
    this.previousKey = parseOptionalRsaPublicKey(previousPublicKey);
    Map<String, PublicKey> clean = new LinkedHashMap<>();
    if (keyPublicKeys != null) {
      keyPublicKeys.forEach((k, v) -> {
        if (k != null && !k.isBlank()) {
          PublicKey parsed = parseOptionalRsaPublicKey(v);
          if (parsed != null) {
            clean.put(k.trim(), parsed);
          }
        }
      });
    }
    this.keyPublicKeys = Map.copyOf(clean);
  }

  /**
   * Parses {@code keyId=base64OrPem} entries separated by {@code ,} or {@code ;} (splitting each
   * entry on the first {@code =} so Base64 padding is preserved).
   */
  public static CallbackPublicKeyResolver fromCsv(
      String activePublicKey, String previousPublicKey, String keyPublicKeysCsv) {
    Map<String, String> parsed = new LinkedHashMap<>();
    if (keyPublicKeysCsv != null && !keyPublicKeysCsv.isBlank()
        && !keyPublicKeysCsv.trim().startsWith("CHANGE_ME")) {
      for (String pair : keyPublicKeysCsv.split("[,;]")) {
        String trimmed = pair.trim();
        int idx = trimmed.indexOf('=');
        if (idx > 0 && idx < trimmed.length() - 1) {
          parsed.put(trimmed.substring(0, idx).trim(), trimmed.substring(idx + 1).trim());
        }
      }
    }
    return new CallbackPublicKeyResolver(activePublicKey, previousPublicKey, parsed);
  }

  public boolean isConfigured() {
    return activeKey != null || !keyPublicKeys.isEmpty();
  }

  /**
   * When {@code keyId} is provided, only the explicitly registered public key for that
   * {@code keyId} is returned (unknown IDs return empty, never falling back to another key).
   */
  public List<PublicKey> resolveCandidates(String keyId) {
    String trimmedKey = keyId == null ? "" : keyId.trim();
    if (!trimmedKey.isEmpty()) {
      PublicKey matched = keyPublicKeys.get(trimmedKey);
      return matched == null ? List.of() : List.of(matched);
    }
    List<PublicKey> out = new ArrayList<>(2);
    if (activeKey != null) {
      out.add(activeKey);
    }
    if (previousKey != null && !previousKey.equals(activeKey)) {
      out.add(previousKey);
    }
    return List.copyOf(out);
  }

  /** Verifies a Base64-encoded {@code SHA256withRSA} signature over UTF-8 {@code payload}. */
  public static boolean verifySha256WithRsa(PublicKey publicKey, String payload, String signatureBase64) {
    if (publicKey == null || payload == null || signatureBase64 == null || signatureBase64.isBlank()) {
      return false;
    }
    try {
      byte[] sigBytes = Base64.getDecoder().decode(signatureBase64.replaceAll("\\s+", ""));
      Signature verifier = Signature.getInstance("SHA256withRSA");
      verifier.initVerify(publicKey);
      verifier.update(payload.getBytes(StandardCharsets.UTF_8));
      return verifier.verify(sigBytes);
    } catch (IllegalArgumentException | GeneralSecurityException ex) {
      return false;
    }
  }

  static PublicKey parseOptionalRsaPublicKey(String raw) {
    if (raw == null || raw.isBlank() || raw.trim().startsWith("CHANGE_ME")) {
      return null;
    }
    String normalized = raw
        .replace("\\n", "\n")
        .replace("-----BEGIN PUBLIC KEY-----", "")
        .replace("-----END PUBLIC KEY-----", "")
        .replaceAll("\\s+", "");
    try {
      byte[] der = Base64.getDecoder().decode(normalized);
      PublicKey key = KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
      if (!"RSA".equalsIgnoreCase(key.getAlgorithm())) {
        throw new IllegalArgumentException("Callback public key must be RSA");
      }
      return key;
    } catch (IllegalArgumentException | GeneralSecurityException ex) {
      throw new IllegalArgumentException("Invalid RSA X.509 public key for webhook callback verification", ex);
    }
  }
}
