package com.company.alop.iam.api.enums;

/** Lifecycle state of an IAM JWT signing key. */
public enum SigningKeyStatus {
  ACTIVE,
  VERIFY_ONLY,
  RETIRED;

  public boolean canSign() {
    return this == ACTIVE;
  }

  public boolean canVerify() {
    return this == ACTIVE || this == VERIFY_ONLY;
  }

  public static SigningKeyStatus fromCode(String code) {
    if (code == null || code.isBlank()) {
      throw new IllegalArgumentException("SigningKeyStatus code is required");
    }
    return SigningKeyStatus.valueOf(code.trim().toUpperCase());
  }
}
