package com.company.alop.iam.api.enums;

/**
 * Lifecycle state of a tenant user membership per IAM-ORGANIZATION STATE-MACHINE.md.
 *
 * <p>Initial state: {@link #ACTIVE}. Valid transitions:
 * <ul>
 *   <li>{@code ACTIVE -> SUSPENDED} (suspend)</li>
 *   <li>{@code SUSPENDED -> ACTIVE} (resume)</li>
 *   <li>{@code ACTIVE -> LEFT} (leave)</li>
 *   <li>{@code SUSPENDED -> LEFT} (leave)</li>
 * </ul>
 */
public enum MembershipStatus {
  ACTIVE,
  SUSPENDED,
  LEFT;

  public boolean canTransitionTo(MembershipStatus target) {
    if (target == null) {
      return false;
    }
    return switch (this) {
      case ACTIVE -> target == SUSPENDED || target == LEFT;
      case SUSPENDED -> target == ACTIVE || target == LEFT;
      case LEFT -> false;
    };
  }

  public boolean isActive() {
    return this == ACTIVE;
  }

  public static MembershipStatus fromCode(String code) {
    if (code == null || code.isBlank()) {
      throw new IllegalArgumentException("Membership status code is required");
    }
    return MembershipStatus.valueOf(code.trim().toUpperCase());
  }
}
