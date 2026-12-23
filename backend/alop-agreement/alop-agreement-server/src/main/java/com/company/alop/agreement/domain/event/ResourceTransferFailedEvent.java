package com.company.alop.agreement.domain.event;

import com.company.alop.agreement.api.event.AgreementEventType;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/** {@code agreement.resource-transfer.failed.v1}. */
public record ResourceTransferFailedEvent(
    long tenantId,
    long transferId,
    long aggregateVersion,
    String transferNo,
    long agreementId,
    String failureStage,
    String failureReason,
    boolean sourceReleased,
    Instant occurredAt) implements DomainEvent {

  @Override public String eventType() { return AgreementEventType.RESOURCE_TRANSFER_FAILED.wireName(); }
  @Override public String aggregateType() { return AgreementEventType.RESOURCE_TRANSFER_FAILED.aggregateType(); }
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
    data.put("failureStage", failureStage);
    data.put("failureReason", failureReason);
    data.put("sourceReleased", sourceReleased);
    return data;
  }
}
