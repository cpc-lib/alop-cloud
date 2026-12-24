package com.company.alop.asset.domain.event;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record AssetValuatedEvent(
    String eventId,
    long tenantId,
    long assetId,
    long valuationId,
    BigDecimal assessedAmount,
    String currency,
    int aggregateVersion,
    Instant occurredAt) implements AssetDomainEvent {

  public static final String EVENT_TYPE = "asset.valuated.v1";

  public AssetValuatedEvent {
    if (eventId == null || eventId.isBlank()) throw new IllegalArgumentException("eventId must not be blank");
    if (tenantId <= 0 || assetId <= 0 || valuationId <= 0) {
      throw new IllegalArgumentException("identifiers must be positive");
    }
    Objects.requireNonNull(assessedAmount, "assessedAmount must not be null");
    if (assessedAmount.signum() <= 0) throw new IllegalArgumentException("assessedAmount must be positive");
    if (currency == null || currency.isBlank()) throw new IllegalArgumentException("currency must not be blank");
    if (aggregateVersion < 0) throw new IllegalArgumentException("aggregateVersion must not be negative");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override public String eventType() { return EVENT_TYPE; }
  @Override public String aggregateType() { return "Asset"; }
  @Override public String aggregateId() { return Long.toString(assetId); }
}
