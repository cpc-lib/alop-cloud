package com.company.alop.framework.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class InternalTokenVerifierTest {

  @Test
  void failsClosedWhenUnconfigured() {
    InternalTokenVerifier verifier = new InternalTokenVerifier("   ");
    assertFalse(verifier.isConfigured());
    assertEquals(InternalTokenVerifier.Result.NOT_CONFIGURED, verifier.verify("anything"));
    assertEquals(InternalTokenVerifier.Result.NOT_CONFIGURED, verifier.verify(null));
  }

  @Test
  void matchesExactTokenAndDeniesMismatchOrBlank() {
    InternalTokenVerifier verifier = new InternalTokenVerifier(" secret-token-123 ");
    assertTrue(verifier.isConfigured());
    assertEquals(InternalTokenVerifier.Result.ALLOWED, verifier.verify("secret-token-123"));
    assertEquals(InternalTokenVerifier.Result.ALLOWED, verifier.verify("  secret-token-123 "));
    assertEquals(InternalTokenVerifier.Result.DENIED, verifier.verify("wrong"));
    assertEquals(InternalTokenVerifier.Result.DENIED, verifier.verify(""));
    assertEquals(InternalTokenVerifier.Result.DENIED, verifier.verify(null));
  }
}
