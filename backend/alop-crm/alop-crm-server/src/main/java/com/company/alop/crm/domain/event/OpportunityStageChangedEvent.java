package com.company.alop.crm.domain.event;

import java.time.Instant;

public record OpportunityStageChangedEvent(
    long opportunityId, long tenantId, String opportunityNo, long customerId,
    String fromStage, String toStage, String lostReasonCode, Instant occurredAt)
    implements DomainEvent {
  @Override public String eventType() { return "crm.opportunity.stage-changed.v1"; }
  @Override public String aggregateType() { return "Opportunity"; }
  @Override public String aggregateId() { return Long.toString(opportunityId); }
}
