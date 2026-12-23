package com.company.alop.crm.domain.event;

import java.time.Instant;

public record QuotationExpiredEvent(
    long quotationId, long tenantId, String quotationNo, int versionNo, Instant occurredAt)
    implements DomainEvent {
  @Override public String eventType() { return "crm.quotation.expired.v1"; }
  @Override public String aggregateType() { return "Quotation"; }
  @Override public String aggregateId() { return Long.toString(quotationId); }
}
