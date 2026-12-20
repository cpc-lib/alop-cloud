package com.company.alop.iam.infrastructure.integration;

import static org.junit.jupiter.api.Assertions.assertArrayEquals;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.junit.jupiter.api.Test;

class HttpKmsEnvelopeKeyEncryptionAdapterTest {

  @Test
  void encryptsAndDecryptsViaKmsEnvelopeAndRejectsUnconfiguredOrTamperedAad() {
    var uncfg = new HttpKmsEnvelopeKeyEncryptionAdapter("https://kms.example.com", "key-1", "CHANGE_ME",
        Duration.ofSeconds(2), (u, t, j, to) -> new HttpKmsEnvelopeKeyEncryptionAdapter.RawResponse(200, "{}"));
    assertFalse(uncfg.isConfigured());
    assertThrows(IllegalStateException.class, () -> uncfg.encrypt("pk".getBytes(StandardCharsets.UTF_8), "k1", "RS256"));

    Map<String, String> wrappedStore = new ConcurrentHashMap<>();
    var adapter = new HttpKmsEnvelopeKeyEncryptionAdapter(
        "https://kms.example.com", "kms-master-1", "kms-tok", Duration.ofSeconds(2),
        (uri, token, json, to) -> {
          assertEquals("kms-tok", token);
          var mapper = new com.fasterxml.jackson.databind.ObjectMapper();
          var node = mapper.readTree(json);
          if (uri.getPath().endsWith("/wrap")) {
            String wrapped = "w-" + wrappedStore.size();
            wrappedStore.put(wrapped, node.path("plaintext").asText());
            return new HttpKmsEnvelopeKeyEncryptionAdapter.RawResponse(200, "{\"ciphertext\":\"" + wrapped + "\"}");
          }
          String plain = wrappedStore.get(node.path("ciphertext").asText());
          return new HttpKmsEnvelopeKeyEncryptionAdapter.RawResponse(200, "{\"plaintext\":\"" + plain + "\"}");
        });

    assertTrue(adapter.isConfigured());
    assertEquals("http-kms-envelope", adapter.providerId());
    byte[] pkcs8 = "fake-rsa-private-key-bytes-for-test".getBytes(StandardCharsets.UTF_8);
    String envelope = adapter.encrypt(pkcs8, "kid-1", "RS256");
    assertTrue(envelope.startsWith("kms-v1:kms-master-1:"));
    assertFalse(envelope.contains(Base64.getEncoder().encodeToString(pkcs8)));
    assertArrayEquals(pkcs8, adapter.decrypt(envelope, "kid-1", "RS256"));
    // Wrong kid breaks GCM AAD authentication
    assertThrows(IllegalStateException.class, () -> adapter.decrypt(envelope, "kid-OTHER", "RS256"));
  }
}
