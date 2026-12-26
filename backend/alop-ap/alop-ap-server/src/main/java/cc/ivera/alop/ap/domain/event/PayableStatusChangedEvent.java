package cc.ivera.alop.ap.domain.event;

import cc.ivera.alop.ap.api.enums.PayableStatus;
import cc.ivera.alop.ap.api.event.ApEventType;
import java.time.Instant;
import java.util.Objects;

/** Domain event emitted on Payable lifecycle transitions (OVERDUE, CANCELLED, WRITTEN_OFF, PAID). */
public record PayableStatusChangedEvent(
    String eventId,
    long tenantId,
    long payableId,
    PayableStatus previousStatus,
    PayableStatus newStatus,
    String reason,
    Instant occurredAt) implements ApDomainEvent {
  public PayableStatusChangedEvent {
    if (eventId == null || eventId.isBlank() || tenantId <= 0 || payableId <= 0) {
      throw new IllegalArgumentException("PayableStatusChangedEvent fields are invalid");
    }
    Objects.requireNonNull(previousStatus, "previousStatus must not be null");
    Objects.requireNonNull(newStatus, "newStatus must not be null");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override
  public ApEventType eventType() {
    return ApEventType.PAYABLE_STATUS_CHANGED;
  }
}
