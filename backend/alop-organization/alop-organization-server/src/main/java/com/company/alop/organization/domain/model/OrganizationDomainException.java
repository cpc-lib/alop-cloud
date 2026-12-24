package com.company.alop.organization.domain.model;

import java.util.Objects;

/**
 * Domain exception carrying a stable {@link OrganizationErrorCode}.
 */
public class OrganizationDomainException extends RuntimeException {

  private final OrganizationErrorCode errorCode;

  public OrganizationDomainException(OrganizationErrorCode errorCode) {
    this(errorCode, Objects.requireNonNull(errorCode, "errorCode must not be null").defaultMessage());
  }

  public OrganizationDomainException(OrganizationErrorCode errorCode, String message) {
    super(message);
    this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
  }

  public OrganizationErrorCode errorCode() {
    return errorCode;
  }
}
