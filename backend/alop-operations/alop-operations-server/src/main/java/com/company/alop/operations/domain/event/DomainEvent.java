package com.company.alop.operations.domain.event;

import java.time.Instant;

/** Domain event contract published through the transactional outbox. */
public interface DomainEvent {

  String eventType();

  String aggregateType();

  String aggregateId();

  long tenantId();

  Instant occurredAt();
}
