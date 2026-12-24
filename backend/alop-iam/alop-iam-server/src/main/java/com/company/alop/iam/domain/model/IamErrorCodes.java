package com.company.alop.iam.domain.model;

/** Stable domain error codes for IAM-ORGANIZATION invariants and state transitions. */
public final class IamErrorCodes {
  public static final String INVALID_IDENTIFIER = "IAM_INVALID_IDENTIFIER";
  public static final String TENANT_SCOPE_REQUIRED = "IAM_TENANT_SCOPE_REQUIRED";
  public static final String CROSS_TENANT_ACCESS_DENIED = "IAM_CROSS_TENANT_ACCESS_DENIED";
  public static final String MEMBERSHIP_NOT_ACTIVE = "IAM_MEMBERSHIP_NOT_ACTIVE";
  public static final String MEMBERSHIP_INVALID_TRANSITION = "IAM_MEMBERSHIP_INVALID_TRANSITION";
  public static final String ROLE_TENANT_MISMATCH = "IAM_ROLE_TENANT_MISMATCH";
  public static final String ROLE_NOT_ACTIVE = "IAM_ROLE_NOT_ACTIVE";
  public static final String PLATFORM_USER_NOT_ACTIVE = "IAM_PLATFORM_USER_NOT_ACTIVE";
  public static final String PLATFORM_PERMISSION_DENIED = "IAM_PLATFORM_PERMISSION_DENIED";
  public static final String PLATFORM_TENANT_ZERO_FORBIDDEN = "IAM_PLATFORM_TENANT_ZERO_FORBIDDEN";
  public static final String SUPPORT_SESSION_REQUIRED = "IAM_SUPPORT_SESSION_REQUIRED";
  public static final String SUPPORT_SESSION_EXPIRED = "IAM_SUPPORT_SESSION_EXPIRED";
  public static final String SUPPORT_SESSION_REVOKED = "IAM_SUPPORT_SESSION_REVOKED";
  public static final String SUPPORT_SESSION_SCOPE_DENIED = "IAM_SUPPORT_SESSION_SCOPE_DENIED";
  public static final String CHALLENGE_EXPIRED = "IAM_MFA_CHALLENGE_EXPIRED";
  public static final String CHALLENGE_ALREADY_CONSUMED = "IAM_MFA_CHALLENGE_CONSUMED";
  public static final String SAGA_INVALID_TRANSITION = "IAM_PROVISIONING_SAGA_INVALID_TRANSITION";

  private IamErrorCodes() {
  }
}
