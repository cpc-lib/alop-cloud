package com.company.alop.agreement.domain.event;

import com.company.alop.agreement.api.event.AgreementEventType;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** {@code agreement.agreement.expiring.v1} with deterministic triggerKey AGR:{id}:D{n}. */
public record AgreementExpiringEvent(
    long tenantId,
    long agreementId,
    long aggregateVersion,
    long customerId,
    Instant endTime,
    String triggerKey,
    int remainingDays,
    Instant occurredAt) implements DomainEvent {

  @Override public String eventType() { return AgreementEventType.AGREEMENT_EXPIRING.wireName(); }
  @Override public String aggregateType() { return AgreementEventType.AGREEMENT_EXPIRING.aggregateType(); }
  @Override public String aggregateId() { return Long.toString(agreementId); }
  @Override public long aggregateVersion() { return aggregateVersion; }
  @Override public long tenantId() { return tenantId; }
  @Override public Instant occurredAt() { return occurredAt; }

  @Override
  public Map<String, Object> data() {
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("agreementId", agreementId);
    data.put("customerId", customerId);
    data.put("endTime", endTime.toString());
    data.put("triggerKey", triggerKey);
    data.put("remainingDays", remainingDays);
    return data;
  }
}
