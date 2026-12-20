package com.company.alop.iam.infrastructure.integration;

import com.company.alop.iam.application.service.KeyEncryptionPort;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.Objects;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/**
 * Pure-JDK HTTPS KMS envelope-encryption adapter implementing {@link KeyEncryptionPort}.
 * Generates a fresh 32-byte AES-256 DEK locally, encrypts the RSA private key with AES-256-GCM
 * (AAD bound to {@code kid:algorithm}), and delegates DEK wrapping/unwrapping to an external KMS
 * HTTP endpoint ({@code /wrap}, {@code /unwrap}). Never logs DEKs, tokens, or plaintext keys.
 */
public final class HttpKmsEnvelopeKeyEncryptionAdapter implements KeyEncryptionPort {

  private static final String ENVELOPE_PREFIX = "kms-v1:";
  private static final String TRANSFORMATION = "AES/GCM/NoPadding";
  private static final int DEK_BYTES = 32;
  private static final int IV_BYTES = 12;
  private static final int TAG_BITS = 128;
  private static final ObjectMapper MAPPER = new ObjectMapper();

  @FunctionalInterface
  interface Transport {
    RawResponse postJson(URI uri, String bearerToken, String json, Duration timeout)
        throws IOException, InterruptedException;
  }

  record RawResponse(int statusCode, String body) {
  }

  private final String baseUrl;
  private final String keyId;
  private final String apiToken;
  private final Duration timeout;
  private final Transport transport;
  private final SecureRandom random = new SecureRandom();

  public HttpKmsEnvelopeKeyEncryptionAdapter(String baseUrl, String keyId, String apiToken, Duration timeout) {
    this(baseUrl, keyId, apiToken, timeout, defaultTransport(timeout));
  }

  HttpKmsEnvelopeKeyEncryptionAdapter(
      String baseUrl, String keyId, String apiToken, Duration timeout, Transport transport) {
    this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
    this.keyId = keyId == null ? "" : keyId.trim();
    this.apiToken = apiToken == null ? "" : apiToken.trim();
    this.timeout = timeout == null ? Duration.ofSeconds(2) : timeout;
    this.transport = Objects.requireNonNull(transport, "transport must not be null");
  }

  public boolean isConfigured() {
    return isReal(baseUrl) && isReal(keyId) && isReal(apiToken) && isHttps(baseUrl);
  }

  @Override
  public String providerId() {
    return "http-kms-envelope";
  }

  @Override
  public String encrypt(byte[] privateKeyPkcs8, String kid, String algorithm) {
    requireConfigured();
    Objects.requireNonNull(privateKeyPkcs8, "privateKeyPkcs8 must not be null");
    byte[] aad = aad(kid, algorithm);
    byte[] dek = new byte[DEK_BYTES];
    byte[] iv = new byte[IV_BYTES];
    random.nextBytes(dek);
    random.nextBytes(iv);
    try {
      String wrappedDek = callKms("/wrap", Map.of(
          "keyId", keyId,
          "plaintext", Base64.getEncoder().encodeToString(dek),
          "context", kid + ":" + algorithm), "ciphertext");
      Cipher cipher = Cipher.getInstance(TRANSFORMATION);
      cipher.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(dek, "AES"), new GCMParameterSpec(TAG_BITS, iv));
      cipher.updateAAD(aad);
      byte[] ciphertext = cipher.doFinal(privateKeyPkcs8);
      byte[] combined = new byte[IV_BYTES + ciphertext.length];
      System.arraycopy(iv, 0, combined, 0, IV_BYTES);
      System.arraycopy(ciphertext, 0, combined, IV_BYTES, ciphertext.length);
      return ENVELOPE_PREFIX + keyId + ":" + wrappedDek + ":" + Base64.getEncoder().encodeToString(combined);
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("KMS envelope encryption failed", ex);
    } finally {
      java.util.Arrays.fill(dek, (byte) 0);
    }
  }

  @Override
  public byte[] decrypt(String encodedCiphertext, String kid, String algorithm) {
    requireConfigured();
    if (encodedCiphertext == null || !encodedCiphertext.startsWith(ENVELOPE_PREFIX)) {
      throw new IllegalStateException("Unsupported KMS envelope ciphertext format");
    }
    String[] parts = encodedCiphertext.substring(ENVELOPE_PREFIX.length()).split(":", 3);
    if (parts.length != 3 || parts[0].isBlank() || parts[1].isBlank() || parts[2].isBlank()) {
      throw new IllegalStateException("Malformed KMS envelope ciphertext");
    }
    String envKeyId = parts[0];
    String wrappedDek = parts[1];
    byte[] combined = Base64.getDecoder().decode(parts[2]);
    if (combined.length <= IV_BYTES + (TAG_BITS / 8)) {
      throw new IllegalStateException("KMS envelope payload is truncated");
    }
    byte[] iv = new byte[IV_BYTES];
    byte[] ciphertext = new byte[combined.length - IV_BYTES];
    System.arraycopy(combined, 0, iv, 0, IV_BYTES);
    System.arraycopy(combined, IV_BYTES, ciphertext, 0, ciphertext.length);

    String dekB64 = callKms("/unwrap", Map.of(
        "keyId", envKeyId,
        "ciphertext", wrappedDek,
        "context", kid + ":" + algorithm), "plaintext");
    byte[] dek = Base64.getDecoder().decode(dekB64);
    try {
      if (dek.length != DEK_BYTES) {
        throw new IllegalStateException("Unwrapped KMS DEK has invalid length");
      }
      Cipher cipher = Cipher.getInstance(TRANSFORMATION);
      cipher.init(Cipher.DECRYPT_MODE, new SecretKeySpec(dek, "AES"), new GCMParameterSpec(TAG_BITS, iv));
      cipher.updateAAD(aad(kid, algorithm));
      return cipher.doFinal(ciphertext);
    } catch (GeneralSecurityException ex) {
      throw new IllegalStateException("KMS envelope decryption failed (tampered payload or key mismatch)", ex);
    } finally {
      java.util.Arrays.fill(dek, (byte) 0);
    }
  }

  private String callKms(String path, Map<String, String> body, String responseField) {
    String norm = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
    try {
      String json = MAPPER.writeValueAsString(body);
      RawResponse resp = transport.postJson(URI.create(norm + path), apiToken, json, timeout);
      if (resp == null || resp.statusCode() != 200 || resp.body() == null || resp.body().isBlank()) {
        throw new IllegalStateException("KMS endpoint returned an invalid response");
      }
      JsonNode node = MAPPER.readTree(resp.body());
      String val = node == null ? "" : node.path(responseField).asText("");
      if (val.isBlank()) {
        throw new IllegalStateException("KMS endpoint response missing required field");
      }
      return val;
    } catch (InterruptedException ex) {
      Thread.currentThread().interrupt();
      throw new IllegalStateException("KMS call interrupted", ex);
    } catch (IOException ex) {
      throw new IllegalStateException("KMS transport failure", ex);
    }
  }

  private void requireConfigured() {
    if (!isConfigured()) {
      throw new IllegalStateException("KMS envelope encryption provider is not configured");
    }
  }

  private static byte[] aad(String kid, String algorithm) {
    if (kid == null || kid.isBlank() || algorithm == null || algorithm.isBlank()) {
      throw new IllegalArgumentException("kid and algorithm must not be blank");
    }
    return (kid + ":" + algorithm).getBytes(StandardCharsets.UTF_8);
  }

  private static boolean isReal(String val) {
    return val != null && !val.isBlank() && !val.startsWith("CHANGE_ME");
  }

  private static boolean isHttps(String raw) {
    try {
      URI u = URI.create(raw);
      return "https".equalsIgnoreCase(u.getScheme()) && u.getHost() != null && !u.getHost().isBlank();
    } catch (IllegalArgumentException ex) {
      return false;
    }
  }

  private static Transport defaultTransport(Duration timeout) {
    Duration eff = timeout == null ? Duration.ofSeconds(2) : timeout;
    HttpClient client = HttpClient.newBuilder()
        .connectTimeout(eff)
        .followRedirects(HttpClient.Redirect.NEVER)
        .build();
    return (uri, token, json, reqTimeout) -> {
      HttpRequest req = HttpRequest.newBuilder(uri)
          .POST(HttpRequest.BodyPublishers.ofString(json, StandardCharsets.UTF_8))
          .timeout(reqTimeout)
          .header("Content-Type", "application/json")
          .header("Authorization", "Bearer " + token)
          .build();
      HttpResponse<String> r = client.send(req, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
      return new RawResponse(r.statusCode(), r.body());
    };
  }
}
