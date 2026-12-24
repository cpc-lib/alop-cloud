package com.company.alop.iam.domain.model;

/** Strongly typed positive tenant identifier; {@code 0} is strictly forbidden as an identity substitute. */
public record TenantId(long value) {
  public TenantId {
    if (value <= 0) {
      throw new IamDomainException(
          IamErrorCodes.TENANT_SCOPE_REQUIRED, 400, "TenantId must be strictly positive");
    }
  }

  public static TenantId of(long value) {
    return new TenantId(value);
  }
}
