package com.company.alop.asset.domain.event;

import com.company.alop.asset.api.event.AssetEventType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record UtilityMeterReadingVerifiedEvent(
    String eventId,
    long tenantId,
    long meterId,
    long readingId,
    BigDecimal consumption,
    int aggregateVersion,
    Instant occurredAt) implements AssetDomainEvent {

  public UtilityMeterReadingVerifiedEvent {
    if (eventId == null || eventId.isBlank()) throw new IllegalArgumentException("eventId must not be blank");
    if (tenantId <= 0 || meterId <= 0 || readingId <= 0) {
      throw new IllegalArgumentException("identifiers must be positive");
    }
    Objects.requireNonNull(consumption, "consumption must not be null");
    if (aggregateVersion < 0) throw new IllegalArgumentException("aggregateVersion must not be negative");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override public String eventType() { return AssetEventType.UTILITY_METER_READING_VERIFIED.value(); }
  @Override public String aggregateType() { return "UtilityMeter"; }
  @Override public String aggregateId() { return Long.toString(meterId); }
}
