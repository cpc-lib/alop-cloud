package com.company.alop.iam.application.service;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import com.company.alop.framework.common.error.BusinessException;
import org.junit.jupiter.api.Test;

class PasswordPolicyTest {

  @Test
  void enforcesLengthCategoriesWhitespaceAndUsernameRules() {
    assertDoesNotThrow(() -> PasswordPolicy.validate("alice", "StrongPass#1"));
    assertDoesNotThrow(() -> PasswordPolicy.validate("alice", "Secure2026"));

    assertEquals("WEAK_PASSWORD",
        assertThrows(BusinessException.class, () -> PasswordPolicy.validate("alice", "Ab1#")).error().code());
    assertEquals("WEAK_PASSWORD",
        assertThrows(BusinessException.class, () -> PasswordPolicy.validate("alice", "onlylowercase123")).error().code());
    assertEquals("WEAK_PASSWORD",
        assertThrows(BusinessException.class, () -> PasswordPolicy.validate("alice", "Strong Pass#1")).error().code());
    assertEquals("WEAK_PASSWORD",
        assertThrows(BusinessException.class, () -> PasswordPolicy.validate("alice", "Alice#2026")).error().code());
  }
}
