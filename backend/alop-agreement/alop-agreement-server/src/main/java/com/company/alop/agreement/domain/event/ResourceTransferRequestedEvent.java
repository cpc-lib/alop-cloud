package com.company.alop.agreement.domain.event;

import com.company.alop.agreement.api.event.AgreementEventType;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** {@code agreement.resource-transfer.requested.v1}. */
public record ResourceTransferRequestedEvent(
    long tenantId,
    long transferId,
    long aggregateVersion,
    String transferNo,
    long agreementId,
    long fromResourceUnitId,
    long toResourceUnitId,
    Instant requestedEffectiveAt,
    String reasonType,
    Instant occurredAt) implements DomainEvent {

  @Override public String eventType() { return AgreementEventType.RESOURCE_TRANSFER_REQUESTED.wireName(); }
  @Override public String aggregateType() { return AgreementEventType.RESOURCE_TRANSFER_REQUESTED.aggregateType(); }
  @Override public String aggregateId() { return Long.toString(transferId); }
  @Override public long aggregateVersion() { return aggregateVersion; }
  @Override public long tenantId() { return tenantId; }
  @Override public Instant occurredAt() { return occurredAt; }

  @Override
  public Map<String, Object> data() {
    Map<String, Object> data = new LinkedHashMap<>();
    data.put("transferId", transferId);
    data.put("transferNo", transferNo);
    data.put("agreementId", agreementId);
    data.put("fromResourceUnitId", fromResourceUnitId);
    data.put("toResourceUnitId", toResourceUnitId);
    data.put("requestedEffectiveAt", requestedEffectiveAt.toString());
    data.put("reasonType", reasonType);
    return data;
  }
}
