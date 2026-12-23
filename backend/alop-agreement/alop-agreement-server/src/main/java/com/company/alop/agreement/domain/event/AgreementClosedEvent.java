package com.company.alop.agreement.domain.event;

import com.company.alop.agreement.api.event.AgreementEventType;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** {@code agreement.agreement.closed.v1}. */
public record AgreementClosedEvent(
    long tenantId,
    long agreementId,
    long aggregateVersion,
    String agreementNo,
    long customerId,
    Instant closedAt,
    String closureReason,
    boolean settlementCompleted) implements DomainEvent {

  @Override public String eventType() { return AgreementEventType.AGREEMENT_CLOSED.wireName(); }
  @Override public String aggregateType() { return AgreementEventType.AGREEMENT_CLOSED.aggregateType(); }
  @Override public String aggregateId() { return Long.toString(agreementId); }
  @Override public long aggregateVersion() { return aggregateVersion; }
  @Override public long tenantId() { return tenantId; }
  @Override public Instant occurredAt() { return closedAt; }

  @Override
  public Map<String, Object> data() {
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("agreementId", agreementId);
    data.put("agreementNo", agreementNo);
    data.put("customerId", customerId);
    data.put("closedAt", closedAt.toString());
    data.put("closureReason", closureReason);
    data.put("settlementCompleted", settlementCompleted);
    return data;
  }
}
