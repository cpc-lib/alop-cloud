package com.company.alop.iam.domain.event;

import java.time.Instant;
import java.util.Objects;

/** Domain event emitted when a platform support session is created, accessed, or revoked. */
public record SupportSessionAuditEvent(
    String eventId,
    long tenantId,
    long staffUserId,
    String sessionId,
    String action,
    String reason,
    Instant occurredAt) implements IamDomainEvent {

  public static final String EVENT_TYPE = "iam.support-session.audited.v1";

  public SupportSessionAuditEvent {
    if (eventId == null || eventId.isBlank()) {
      throw new IllegalArgumentException("eventId is required");
    }
    if (tenantId <= 0 || staffUserId <= 0) {
      throw new IllegalArgumentException("tenantId and staffUserId must be positive");
    }
    if (sessionId == null || sessionId.isBlank() || action == null || action.isBlank()) {
      throw new IllegalArgumentException("sessionId and action are required");
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override
  public String eventType() {
    return EVENT_TYPE;
  }
}
