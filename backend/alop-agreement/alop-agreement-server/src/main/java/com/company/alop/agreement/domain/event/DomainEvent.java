package com.company.alop.agreement.domain.event;

import java.time.Instant;
import java.util.Map;

/** Pure domain event ready to be serialized into the registry event envelope. */
public interface DomainEvent {

  String eventType();

  String aggregateType();

  String aggregateId();

  long aggregateVersion();

  long tenantId();

  Instant occurredAt();

  Map<String, Object> data();
}
