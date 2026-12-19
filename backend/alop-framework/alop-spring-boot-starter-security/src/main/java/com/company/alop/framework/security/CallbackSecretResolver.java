package com.company.alop.framework.security;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Resolves HMAC webhook secrets supporting zero-downtime rotation via optional
 * {@code X-Callback-Key-Id} lookup or {@code activeSecret} + {@code previousSecret} fallback.
 */
public final class CallbackSecretResolver {

  private final String activeSecret;
  private final String previousSecret;
  private final Map<String, String> keySecrets;

  public CallbackSecretResolver(String activeSecret) {
    this(activeSecret, "", Map.of());
  }

  public CallbackSecretResolver(String activeSecret, String previousSecret, Map<String, String> keySecrets) {
    this.activeSecret = activeSecret == null ? "" : activeSecret.trim();
    this.previousSecret = previousSecret == null ? "" : previousSecret.trim();
    Map<String, String> clean = new LinkedHashMap<>();
    if (keySecrets != null) {
      keySecrets.forEach((k, v) -> {
        if (k != null && !k.isBlank() && v != null && !v.isBlank()) {
          clean.put(k.trim(), v.trim());
        }
      });
    }
    this.keySecrets = Map.copyOf(clean);
  }

  public static CallbackSecretResolver fromCsv(String activeSecret, String previousSecret, String keySecretsCsv) {
    Map<String, String> parsed = new LinkedHashMap<>();
    if (keySecretsCsv != null && !keySecretsCsv.isBlank()) {
      for (String pair : keySecretsCsv.split(",")) {
        int idx = pair.indexOf('=');
        if (idx > 0 && idx < pair.length() - 1) {
          parsed.put(pair.substring(0, idx).trim(), pair.substring(idx + 1).trim());
        }
      }
    }
    return new CallbackSecretResolver(activeSecret, previousSecret, parsed);
  }

  public boolean isConfigured() {
    return !activeSecret.isEmpty() || !keySecrets.isEmpty();
  }

  /**
   * When {@code keyId} is provided, only the explicitly registered secret for that {@code keyId}
   * is returned (unknown IDs return empty, never falling back to another secret).
   * When {@code keyId} is omitted, returns active (and optional previous) secrets.
   */
  public List<String> resolveCandidates(String keyId) {
    String trimmedKey = keyId == null ? "" : keyId.trim();
    if (!trimmedKey.isEmpty()) {
      String matched = keySecrets.get(trimmedKey);
      return matched == null ? List.of() : List.of(matched);
    }
    List<String> out = new ArrayList<>(2);
    if (!activeSecret.isEmpty()) {
      out.add(activeSecret);
    }
    if (!previousSecret.isEmpty() && !previousSecret.equals(activeSecret)) {
      out.add(previousSecret);
    }
    return List.copyOf(out);
  }
}
