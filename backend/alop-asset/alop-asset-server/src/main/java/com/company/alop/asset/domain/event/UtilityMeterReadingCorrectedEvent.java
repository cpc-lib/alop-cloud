package com.company.alop.asset.domain.event;

import com.company.alop.asset.api.event.AssetEventType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record UtilityMeterReadingCorrectedEvent(
    String eventId,
    long tenantId,
    long meterId,
    long originalReadingId,
    long correctedReadingId,
    BigDecimal delta,
    int aggregateVersion,
    Instant occurredAt) implements AssetDomainEvent {

  public UtilityMeterReadingCorrectedEvent {
    if (eventId == null || eventId.isBlank()) throw new IllegalArgumentException("eventId must not be blank");
    if (tenantId <= 0 || meterId <= 0 || originalReadingId <= 0 || correctedReadingId <= 0) {
      throw new IllegalArgumentException("identifiers must be positive");
    }
    Objects.requireNonNull(delta, "delta must not be null");
    if (aggregateVersion < 0) throw new IllegalArgumentException("aggregateVersion must not be negative");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override public String eventType() { return AssetEventType.UTILITY_METER_READING_CORRECTED.value(); }
  @Override public String aggregateType() { return "UtilityMeter"; }
  @Override public String aggregateId() { return Long.toString(meterId); }
}
