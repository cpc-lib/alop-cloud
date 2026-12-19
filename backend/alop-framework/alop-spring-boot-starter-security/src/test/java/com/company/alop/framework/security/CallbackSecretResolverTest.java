package com.company.alop.framework.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class CallbackSecretResolverTest {

  @Test
  void resolvesActivePreviousAndExplicitKeyIdsWithoutCrossKeyFallback() {
    assertFalse(new CallbackSecretResolver("").isConfigured());
    assertTrue(new CallbackSecretResolver("").resolveCandidates(null).isEmpty());

    CallbackSecretResolver resolver = CallbackSecretResolver.fromCsv("new-sec", "old-sec", "k2=new-sec, k1=old-sec");
    assertTrue(resolver.isConfigured());
    assertEquals(List.of("new-sec", "old-sec"), resolver.resolveCandidates(null));
    assertEquals(List.of("new-sec"), resolver.resolveCandidates("k2"));
    assertEquals(List.of("old-sec"), resolver.resolveCandidates("k1"));
    assertTrue(resolver.resolveCandidates("k-unknown").isEmpty());
  }
}
