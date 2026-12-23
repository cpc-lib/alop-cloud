package com.company.alop.agreement.domain.event;

import com.company.alop.agreement.api.event.AgreementEventType;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** {@code agreement.agreement.effective.v1}. */
public record AgreementEffectiveEvent(
    long tenantId,
    long agreementId,
    long aggregateVersion,
    String agreementNo,
    long customerId,
    Instant effectiveAt,
    Instant endTime,
    List<Long> resourceUnitIds,
    Instant occurredAt) implements DomainEvent {

  public AgreementEffectiveEvent {
    resourceUnitIds = resourceUnitIds == null ? List.of() : List.copyOf(resourceUnitIds);
  }

  @Override public String eventType() { return AgreementEventType.AGREEMENT_EFFECTIVE.wireName(); }
  @Override public String aggregateType() { return AgreementEventType.AGREEMENT_EFFECTIVE.aggregateType(); }
  @Override public String aggregateId() { return Long.toString(agreementId); }
  @Override public long aggregateVersion() { return aggregateVersion; }
  @Override public long tenantId() { return tenantId; }
  @Override public Instant occurredAt() { return occurredAt; }

  @Override
  public Map<String, Object> data() {
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("agreementId", agreementId);
    data.put("agreementNo", agreementNo);
    data.put("customerId", customerId);
    data.put("effectiveAt", effectiveAt.toString());
    data.put("endTime", endTime.toString());
    data.put("resourceUnitIds", resourceUnitIds);
    return data;
  }
}
