package com.company.alop.ap.domain.event;

import com.company.alop.ap.api.event.ApEventType;
import java.time.Instant;

/** Sealed hierarchy of AP domain events emitted via Outbox inside local transactions. */
public sealed interface ApDomainEvent
    permits PayableCreatedEvent,
        PayableAdjustedEvent,
        PayableStatusChangedEvent,
        PaymentRequestCreatedEvent,
        PaymentRequestApprovedEvent,
        PayoutSucceededEvent,
        PayoutFailedEvent,
        PayoutUnknownEvent {

  String eventId();

  long tenantId();

  ApEventType eventType();

  Instant occurredAt();
}
