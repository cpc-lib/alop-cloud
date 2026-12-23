package com.company.alop.finance.domain.event;

import java.time.Instant;

public interface DomainEvent {

  String eventType();

  String aggregateType();

  String aggregateId();

  long tenantId();

  Instant occurredAt();
}
