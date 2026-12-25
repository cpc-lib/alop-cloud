package com.company.alop.payment.infrastructure.payout;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.framework.common.error.BusinessException;
import java.security.SecureRandom;
import java.util.Base64;
import org.junit.jupiter.api.Test;

class SensitiveAccountCryptoTest {

  @Test
  void encryptsWithRandomIvRoundTripsAndFailsClosedWithoutKey() {
    // Missing or invalid key fails closed with 503
    BusinessException missing = assertThrows(BusinessException.class,
        () -> SensitiveAccountCrypto.encrypt("6222020200001234", ""));
    assertEquals(503, missing.error().httpStatus());

    byte[] rawKey = new byte[32];
    new SecureRandom().nextBytes(rawKey);
    String b64Key = Base64.getEncoder().encodeToString(rawKey);

    String c1 = SensitiveAccountCrypto.encrypt("6222020200001234", b64Key);
    String c2 = SensitiveAccountCrypto.encrypt("6222020200001234", b64Key);
    assertTrue(c1.startsWith("enc:v1:"));
    assertNotEquals(c1, c2); // Random GCM IV guarantees semantic security
    assertEquals("6222020200001234", SensitiveAccountCrypto.decrypt(c1, b64Key));
    assertEquals("****1234", SensitiveAccountCrypto.mask("6222020200001234"));
  }
}
