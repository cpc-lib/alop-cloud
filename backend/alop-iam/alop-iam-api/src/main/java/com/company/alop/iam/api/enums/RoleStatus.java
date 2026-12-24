package com.company.alop.iam.api.enums;

/** Lifecycle state of a tenant or platform role. */
public enum RoleStatus {
  ACTIVE,
  DISABLED;

  public boolean isActive() {
    return this == ACTIVE;
  }

  public static RoleStatus fromCode(String code) {
    if (code == null || code.isBlank()) {
      throw new IllegalArgumentException("Role status code is required");
    }
    return RoleStatus.valueOf(code.trim().toUpperCase());
  }
}
