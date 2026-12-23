package com.company.alop.crm.domain.event;

import java.time.Instant;

public record CustomerCreatedEvent(
    long customerId, long tenantId, String customerNo, String customerType, String customerName,
    Instant occurredAt) implements DomainEvent {
  @Override public String eventType() { return "crm.customer.created.v1"; }
  @Override public String aggregateType() { return "Customer"; }
  @Override public String aggregateId() { return Long.toString(customerId); }
}
