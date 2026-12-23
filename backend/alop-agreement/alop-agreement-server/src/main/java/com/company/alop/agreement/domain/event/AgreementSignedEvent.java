package com.company.alop.agreement.domain.event;

import com.company.alop.agreement.api.event.AgreementEventType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** {@code agreement.agreement.signed.v1}. */
public record AgreementSignedEvent(
    long tenantId,
    long agreementId,
    long aggregateVersion,
    String agreementNo,
    long customerId,
    String agreementType,
    Instant startTime,
    Instant endTime,
    String currency,
    BigDecimal totalAmount,
    List<Item> items,
    Instant occurredAt) implements DomainEvent {

  public record Item(long resourceUnitId, long offeringId, Instant startTime, Instant endTime) {}

  public AgreementSignedEvent {
    items = items == null ? List.of() : List.copyOf(items);
  }

  @Override public String eventType() { return AgreementEventType.AGREEMENT_SIGNED.wireName(); }
  @Override public String aggregateType() { return AgreementEventType.AGREEMENT_SIGNED.aggregateType(); }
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
    data.put("agreementType", agreementType);
    data.put("startTime", startTime.toString());
    data.put("endTime", endTime.toString());
    data.put("currency", currency);
    data.put("totalAmount", totalAmount.toPlainString());
    List<Map<String, Object>> payloadItems = new ArrayList<>();
    for (Item item : items) {
      Map<String, Object> row = new LinkedHashMap<>();
      row.put("resourceUnitId", item.resourceUnitId());
      row.put("offeringId", item.offeringId());
      row.put("startTime", item.startTime().toString());
      row.put("endTime", item.endTime().toString());
      payloadItems.add(row);
    }
    data.put("items", payloadItems);
    return data;
  }
}
