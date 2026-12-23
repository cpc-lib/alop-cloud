package com.company.alop.agreement.domain.event;

import com.company.alop.agreement.api.event.AgreementEventType;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** {@code agreement.agreement.party-changed.v1}. */
public record AgreementPartyChangedEvent(
    long tenantId,
    long agreementId,
    long aggregateVersion,
    long changeId,
    Instant occurredAt) implements DomainEvent {

  @Override public String eventType() { return AgreementEventType.AGREEMENT_PARTY_CHANGED.wireName(); }
  @Override public String aggregateType() { return AgreementEventType.AGREEMENT_PARTY_CHANGED.aggregateType(); }
  @Override public String aggregateId() { return Long.toString(agreementId); }
  @Override public long aggregateVersion() { return aggregateVersion; }
  @Override public long tenantId() { return tenantId; }
  @Override public Instant occurredAt() { return occurredAt; }

  @Override
  public Map<String, Object> data() {
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("agreementId", agreementId);
    data.put("changeId", changeId);
    return data;
  }
}
