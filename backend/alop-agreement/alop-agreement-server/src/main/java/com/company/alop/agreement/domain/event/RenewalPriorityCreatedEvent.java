package com.company.alop.agreement.domain.event;

import com.company.alop.agreement.api.event.AgreementEventType;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** {@code agreement.renewal-priority.created.v1}. */
public record RenewalPriorityCreatedEvent(
    long tenantId,
    long renewalPriorityId,
    long aggregateVersion,
    long agreementId,
    long customerId,
    String priorityType,
    Instant expireAt,
    String triggerKey,
    Instant occurredAt) implements DomainEvent {

  @Override public String eventType() { return AgreementEventType.RENEWAL_PRIORITY_CREATED.wireName(); }
  @Override public String aggregateType() { return AgreementEventType.RENEWAL_PRIORITY_CREATED.aggregateType(); }
  @Override public String aggregateId() { return Long.toString(renewalPriorityId); }
  @Override public long aggregateVersion() { return aggregateVersion; }
  @Override public long tenantId() { return tenantId; }
  @Override public Instant occurredAt() { return occurredAt; }

  @Override
  public Map<String, Object> data() {
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("renewalPriorityId", renewalPriorityId);
    data.put("agreementId", agreementId);
    data.put("customerId", customerId);
    data.put("priorityType", priorityType);
    data.put("expireAt", expireAt.toString());
    data.put("triggerKey", triggerKey);
    return data;
  }
}
