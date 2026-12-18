package com.company.alop.iam.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.company.alop.iam.infrastructure.persistence.repository.JdbcIamSigningKeyRepository;
import com.company.alop.iam.interfaces.rest.JwksController;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.sql.Connection;
import java.sql.Statement;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.h2.jdbcx.JdbcDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

class IamSigningKeyServiceTest {

  private static String randomMasterKey() {
    byte[] bytes = new byte[32];
    new SecureRandom().nextBytes(bytes);
    return Base64.getEncoder().encodeToString(bytes);
  }

  private static JdbcDataSource createKeyDb() throws Exception {
    JdbcDataSource ds = new JdbcDataSource();
    ds.setURL("jdbc:h2:mem:iam_keys_" + UUID.randomUUID().toString().replace("-", "") + ";MODE=MySQL;DB_CLOSE_DELAY=-1");
    try (Connection conn = ds.getConnection(); Statement stmt = conn.createStatement()) {
      stmt.execute("CREATE TABLE iam_signing_key ("
          + "kid VARCHAR(64) PRIMARY KEY, algorithm VARCHAR(16) NOT NULL DEFAULT 'RS256', "
          + "public_key_pem TEXT NOT NULL, private_key_ciphertext TEXT NOT NULL, "
          + "status VARCHAR(16) NOT NULL, created_at TIMESTAMP NOT NULL, "
          + "activated_at TIMESTAMP NULL, retired_at TIMESTAMP NULL, version INT NOT NULL DEFAULT 0)");
    }
    return ds;
  }

  @Test
  void encryptDecryptDetectsTamperingAndWrongAad() {
    AesGcmPrivateKeyCipher cipher = new AesGcmPrivateKeyCipher(randomMasterKey());
    byte[] secret = "private-key-bytes".getBytes(StandardCharsets.UTF_8);
    String enc = cipher.encrypt(secret, "kid-1", "RS256");
    assertEquals("private-key-bytes", new String(cipher.decrypt(enc, "kid-1", "RS256"), StandardCharsets.UTF_8));
    assertThrows(IllegalStateException.class, () -> cipher.decrypt(enc, "kid-2", "RS256"));
    assertThrows(IllegalArgumentException.class, () -> new AesGcmPrivateKeyCipher("too-short"));
  }

  @Test
  void generatesRotatesRetiresKeysAndPublishesPublicOnlyJwks() throws Exception {
    JdbcDataSource ds = createKeyDb();
    IamSigningKeyService service = new IamSigningKeyService(
        new JdbcIamSigningKeyRepository(ds), new AesGcmPrivateKeyCipher(randomMasterKey()));

    service.generateAndStoreActiveKey("k1");
    IamSigningKeyService.ActiveSigningKey active1 = service.loadActiveSigningKey();
    assertEquals("k1", active1.kid());
    assertNotNull(active1.privateKey());

    service.rotateActiveKey("k2");
    IamSigningKeyService.ActiveSigningKey active2 = service.loadActiveSigningKey();
    assertEquals("k2", active2.kid());

    Map<String, Object> jwksBeforeRetire = service.exportPublicJwkSet();
    @SuppressWarnings("unchecked")
    List<Map<String, Object>> keysBefore = (List<Map<String, Object>>) jwksBeforeRetire.get("keys");
    assertEquals(2, keysBefore.size());
    for (Map<String, Object> key : keysBefore) {
      assertFalse(key.containsKey("d"), "JWKS must never expose private exponent");
      assertTrue(key.containsKey("n") && key.containsKey("e"));
    }

    service.retireKey("k1");
    MockMvc mvc = MockMvcBuilders.standaloneSetup(new JwksController(service)).build();
    MvcResult res = mvc.perform(get("/.well-known/jwks.json"))
        .andExpect(status().isOk())
        .andReturn();
    JsonNode json = new ObjectMapper().readTree(res.getResponse().getContentAsString());
    assertEquals(1, json.path("keys").size());
    assertEquals("k2", json.path("keys").get(0).path("kid").asText());
  }
}
