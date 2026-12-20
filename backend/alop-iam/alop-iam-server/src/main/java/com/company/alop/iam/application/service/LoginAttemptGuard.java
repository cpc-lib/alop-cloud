package com.company.alop.iam.application.service;

/**
 * Account-level brute-force protection port tracking consecutive login failures and lockouts.
 */
public interface LoginAttemptGuard {

  boolean isLocked(String accountKey);

  void recordFailure(String accountKey);

  void clearFailures(String accountKey);
}
