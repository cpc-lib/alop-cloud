package com.company.alop.ownersettlement.domain.model;

import java.util.Objects;

/** Pure domain exception carrying a stable business error code and retryability flag. */
public final class OwnerSettlementDomainException extends RuntimeException {

  private final String errorCode;
  private final boolean retryable;

  public OwnerSettlementDomainException(String errorCode, boolean retryable, String message) {
    super(Objects.requireNonNull(message, "message must not be null"));
    this.errorCode = Objects.requireNonNull(errorCode, "errorCode must not be null");
    this.retryable = retryable;
  }

  public String errorCode() {
    return errorCode;
  }

  public boolean retryable() {
    return retryable;
  }
}
