package com.company.alop.iam.application.command;

/** Command to disable (suspend or leave) an existing tenant membership. */
public record DisableMembershipCommand(
    long tenantId,
    long membershipId,
    String reason,
    int expectedVersion) {

  public DisableMembershipCommand {
    if (tenantId <= 0 || membershipId <= 0) {
      throw new IllegalArgumentException("tenantId and membershipId must be positive");
    }
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("reason is required");
    }
    if (expectedVersion < 0) {
      throw new IllegalArgumentException("expectedVersion must not be negative");
    }
    reason = reason.trim();
  }
}
