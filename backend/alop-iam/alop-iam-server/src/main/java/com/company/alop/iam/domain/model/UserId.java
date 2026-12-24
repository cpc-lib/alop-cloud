package com.company.alop.iam.domain.model;

/** Strongly typed positive user identifier. */
public record UserId(long value) {
  public UserId {
    if (value <= 0) {
      throw new IamDomainException(
          IamErrorCodes.INVALID_IDENTIFIER, 400, "UserId must be strictly positive");
    }
  }

  public static UserId of(long value) {
    return new UserId(value);
  }
}
