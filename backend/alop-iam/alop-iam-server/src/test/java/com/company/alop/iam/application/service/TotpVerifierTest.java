package com.company.alop.iam.application.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class TotpVerifierTest {

  // Official RFC 6238 SHA-1 test secret ("12345678901234567890" in Base32)
  private static final String RFC_SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

  @Test
  void matchesRfc6238VectorAndEnforcesTimeWindow() {
    // At epoch second 59, RFC 6238 8-digit SHA-1 value is 94287082 -> last 6 digits 287082
    Instant t59 = Instant.ofEpochSecond(59);
    assertEquals("287082", TotpVerifier.generateCode(RFC_SECRET, t59));
    assertTrue(TotpVerifier.verify(RFC_SECRET, "287082", t59, 0));
    assertTrue(TotpVerifier.verify(RFC_SECRET, "287082", Instant.ofEpochSecond(89), 1));
    assertFalse(TotpVerifier.verify(RFC_SECRET, "287082", Instant.ofEpochSecond(120), 1));
    assertFalse(TotpVerifier.verify(RFC_SECRET, "28708", t59, 1));
    assertFalse(TotpVerifier.verify(RFC_SECRET, "abcdef", t59, 1));
    assertFalse(TotpVerifier.verify("INVALID!1", "287082", t59, 1));
  }

  @Test
  void generatedSecretRoundTripsWithVerification() {
    String secret = TotpVerifier.generateBase32Secret();
    assertEquals(32, secret.length());
    Instant now = Instant.parse("2026-12-20T10:00:00Z");
    String code = TotpVerifier.generateCode(secret, now);
    assertTrue(TotpVerifier.verify(secret, code, now, 1));
    assertFalse(TotpVerifier.verify(secret, code, now.plusSeconds(120), 1));
  }
}
