package com.company.alop.iam.domain.model;

/** Strongly typed positive role identifier. */
public record RoleId(long value) {
  public RoleId {
    if (value <= 0) {
      throw new IamDomainException(
          IamErrorCodes.INVALID_IDENTIFIER, 400, "RoleId must be strictly positive");
    }
  }

  public static RoleId of(long value) {
    return new RoleId(value);
  }
}
