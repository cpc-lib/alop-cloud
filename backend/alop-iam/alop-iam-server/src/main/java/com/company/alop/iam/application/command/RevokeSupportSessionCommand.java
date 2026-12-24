package com.company.alop.iam.application.command;

/** Command to revoke an active platform support session. */
public record RevokeSupportSessionCommand(String sessionId, long operatorUserId, String reason) {
  public RevokeSupportSessionCommand {
    if (sessionId == null || sessionId.isBlank()) {
      throw new IllegalArgumentException("sessionId is required");
    }
    if (operatorUserId <= 0) {
      throw new IllegalArgumentException("operatorUserId must be positive");
    }
    sessionId = sessionId.trim();
    reason = reason == null ? "" : reason.trim();
  }
}
