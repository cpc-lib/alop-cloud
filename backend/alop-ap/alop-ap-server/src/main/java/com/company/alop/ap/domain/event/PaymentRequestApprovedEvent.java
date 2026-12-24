package com.company.alop.ap.domain.event;

import com.company.alop.ap.api.event.ApEventType;
import java.time.Instant;
import java.util.Objects;

/** Domain event emitted when a PaymentRequest is approved after workflow callback and revalidation. */
public record PaymentRequestApprovedEvent(
    String eventId,
    long tenantId,
    long requestId,
    String workflowInstanceId,
    String workflowDecisionId,
    Instant occurredAt) implements ApDomainEvent {
  public PaymentRequestApprovedEvent {
    if (eventId == null || eventId.isBlank() || tenantId <= 0 || requestId <= 0
        || workflowInstanceId == null || workflowInstanceId.isBlank()
        || workflowDecisionId == null || workflowDecisionId.isBlank()) {
      throw new IllegalArgumentException("PaymentRequestApprovedEvent fields are invalid");
    }
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override
  public ApEventType eventType() {
    return ApEventType.PAYMENT_REQUEST_APPROVED;
  }
}
