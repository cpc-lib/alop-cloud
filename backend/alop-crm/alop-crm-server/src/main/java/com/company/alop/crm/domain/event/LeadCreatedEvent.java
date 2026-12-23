package com.company.alop.crm.domain.event;

import java.time.Instant;

public record LeadCreatedEvent(
    long leadId, long tenantId, String leadNo, String source, String name, Instant occurredAt)
    implements DomainEvent {
  @Override public String eventType() { return "crm.lead.created.v1"; }
  @Override public String aggregateType() { return "Lead"; }
  @Override public String aggregateId() { return Long.toString(leadId); }
}
