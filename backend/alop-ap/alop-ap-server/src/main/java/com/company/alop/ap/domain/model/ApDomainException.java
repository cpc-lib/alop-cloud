package com.company.alop.ap.domain.model;

/** Stable domain error for AP invariant and state-machine violations. */
public final class ApDomainException extends IllegalStateException {
  private final String code;

  public ApDomainException(String code, String message) {
    super(message);
    this.code = code;
  }

  public String code() {
    return code;
  }
}
