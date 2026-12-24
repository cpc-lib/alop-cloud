package com.company.alop.iam.domain.model;

/** Strongly typed positive tenant membership identifier. */
public record MembershipId(long value) {
  public MembershipId {
    if (value <= 0) {
      throw new IamDomainException(
          IamErrorCodes.INVALID_IDENTIFIER, 400, "MembershipId must be strictly positive");
    }
  }

  public static MembershipId of(long value) {
    return new MembershipId(value);
  }
}
