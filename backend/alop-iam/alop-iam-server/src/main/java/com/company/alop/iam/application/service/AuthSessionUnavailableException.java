package com.company.alop.iam.application.service;

/**
 * Thrown when the Redis session store is unreachable or fails, enforcing fail-closed 503.
 */
public class AuthSessionUnavailableException extends RuntimeException {

  public AuthSessionUnavailableException(String message, Throwable cause) {
    super(message, cause);
  }
}
