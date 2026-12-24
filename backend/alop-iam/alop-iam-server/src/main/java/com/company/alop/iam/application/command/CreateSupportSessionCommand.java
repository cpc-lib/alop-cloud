package com.company.alop.iam.application.command;

import java.time.Instant;
import java.util.Objects;

/** Command to create an audited, time-boxed platform support session. */
public record CreateSupportSessionCommand(
    long staffUserId,
    long targetTenantId,
    String reason,
    String scope,
    Instant expiresAt) {

  public CreateSupportSessionCommand {
    if (staffUserId <= 0 || targetTenantId <= 0) {
      throw new IllegalArgumentException("staffUserId and targetTenantId must be positive");
    }
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("reason is required");
    }
    Objects.requireNonNull(expiresAt, "expiresAt must not be null");
    reason = reason.trim();
    scope = scope == null || scope.isBlank() ? "READ_ONLY" : scope.trim().toUpperCase();
  }
}
