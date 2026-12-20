package com.company.alop.framework.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.charset.StandardCharsets;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.Signature;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class CallbackPublicKeyResolverTest {

  @Test
  void supportsPemAndBase64KeyIdRotationWithoutFallback() throws Exception {
    KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
    kpg.initialize(2048);
    KeyPair kp1 = kpg.generateKeyPair();
    KeyPair kp2 = kpg.generateKeyPair();
    String pub1 = Base64.getEncoder().encodeToString(kp1.getPublic().getEncoded());
    String pub2Pem = "-----BEGIN PUBLIC KEY-----\n"
        + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.UTF_8))
            .encodeToString(kp2.getPublic().getEncoded())
        + "\n-----END PUBLIC KEY-----";

    assertFalse(CallbackPublicKeyResolver.fromCsv("CHANGE_ME", "", "CHANGE_ME").isConfigured());
    CallbackPublicKeyResolver resolver = CallbackPublicKeyResolver.fromCsv(
        pub2Pem, pub1, "k1=" + pub1 + ";k2=" + pub2Pem);
    assertTrue(resolver.isConfigured());
    assertEquals(2, resolver.resolveCandidates(null).size());
    assertEquals(1, resolver.resolveCandidates("k1").size());
    assertTrue(resolver.resolveCandidates("k99").isEmpty());

    String payload = "1766145600.nonce-1.{\"ok\":true}";
    String sig1 = signRsa2(kp1, payload);
    String sig2 = signRsa2(kp2, payload);
    assertTrue(CallbackPublicKeyResolver.verifySha256WithRsa(resolver.resolveCandidates("k1").get(0), payload, sig1));
    assertFalse(CallbackPublicKeyResolver.verifySha256WithRsa(resolver.resolveCandidates("k1").get(0), payload, sig2));
    assertFalse(CallbackPublicKeyResolver.verifySha256WithRsa(resolver.resolveCandidates("k2").get(0), payload + "x", sig2));
    assertFalse(CallbackPublicKeyResolver.verifySha256WithRsa(resolver.resolveCandidates("k2").get(0), payload, "not-base64!"));
  }

  @Test
  void rejectsMalformedRealPublicKey() {
    assertThrows(IllegalArgumentException.class, () -> new CallbackPublicKeyResolver("not-a-valid-rsa-key"));
  }

  private static String signRsa2(KeyPair kp, String payload) throws Exception {
    Signature s = Signature.getInstance("SHA256withRSA");
    s.initSign(kp.getPrivate());
    s.update(payload.getBytes(StandardCharsets.UTF_8));
    return Base64.getEncoder().encodeToString(s.sign());
  }
}
