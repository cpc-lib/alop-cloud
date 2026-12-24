package com.company.alop.iam.domain.model;

/**
 * Pure domain exception carrying a stable business error code and HTTP status suggestion.
 *
 * <p>No Spring or framework dependencies are permitted in the domain layer.
 */
public class IamDomainException extends RuntimeException {
  private final String errorCode;
  private final int httpStatus;

  public IamDomainException(String errorCode, int httpStatus, String message) {
    super(message);
    if (errorCode == null || errorCode.isBlank()) {
      throw new IllegalArgumentException("errorCode is required");
    }
    this.errorCode = errorCode;
    this.httpStatus = httpStatus;
  }

  public String errorCode() {
    return errorCode;
  }

  public int httpStatus() {
    return httpStatus;
  }
}
