package com.company.alop.iam.infrastructure.config;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class IamAuthConfigurationTest {

  @Test
  void rejectsInsecureOrMalformedTenantDirectoryUrls() {
    assertThrows(IllegalArgumentException.class,
        () -> IamAuthConfiguration.validateHttpsBaseUrl("http://tenant.internal:48100"));
    assertThrows(IllegalArgumentException.class,
        () -> IamAuthConfiguration.validateHttpsBaseUrl("https://user:pass@tenant.internal:48100"));
    assertThrows(IllegalArgumentException.class,
        () -> IamAuthConfiguration.validateHttpsBaseUrl("https://tenant.internal:48100/subpath"));
    assertThrows(IllegalArgumentException.class,
        () -> IamAuthConfiguration.validateHttpsBaseUrl("https://tenant.internal:48100?x=1"));
    assertEquals("https://tenant.internal:48100",
        IamAuthConfiguration.validateHttpsBaseUrl("https://tenant.internal:48100").toString());
  }
}
