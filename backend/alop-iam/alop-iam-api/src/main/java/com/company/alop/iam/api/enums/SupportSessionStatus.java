package com.company.alop.iam.api.enums;

/** Lifecycle state of a time-boxed platform support session. */
public enum SupportSessionStatus {
  ACTIVE,
  REVOKED,
  EXPIRED;

  public boolean isActive() {
    return this == ACTIVE;
  }

  public static SupportSessionStatus fromCode(String code) {
    if (code == null || code.isBlank()) {
      throw new IllegalArgumentException("SupportSessionStatus code is required");
    }
    return SupportSessionStatus.valueOf(code.trim().toUpperCase());
  }
}
