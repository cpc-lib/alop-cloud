package com.company.alop.crm.domain.event;

import java.math.BigDecimal;
import java.time.Instant;

public record QuotationSentEvent(
    long quotationId, long tenantId, String quotationNo, long customerId, long opportunityId,
    int versionNo, BigDecimal totalAmount, Instant validUntil, Instant occurredAt)
    implements DomainEvent {
  @Override public String eventType() { return "crm.quotation.sent.v1"; }
  @Override public String aggregateType() { return "Quotation"; }
  @Override public String aggregateId() { return Long.toString(quotationId); }
}
