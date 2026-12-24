package com.company.alop.asset.domain.event;

import com.company.alop.asset.api.event.AssetEventType;
import java.time.Instant;
import java.util.Objects;

public record ResourceSoldEvent(
    String eventId,
    long tenantId,
    long assetId,
    String assetCode,
    long resourceUnitId,
    String listingNo,
    Long buyerCustomerId,
    int aggregateVersion,
    Instant occurredAt) implements AssetDomainEvent {

  public ResourceSoldEvent {
    if (eventId == null || eventId.isBlank()) throw new IllegalArgumentException("eventId must not be blank");
    if (tenantId <= 0 || assetId <= 0 || resourceUnitId <= 0) {
      throw new IllegalArgumentException("identifiers must be positive");
    }
    if (assetCode == null || assetCode.isBlank()) throw new IllegalArgumentException("assetCode must not be blank");
    if (listingNo == null || listingNo.isBlank()) throw new IllegalArgumentException("listingNo must not be blank");
    if (aggregateVersion < 0) throw new IllegalArgumentException("aggregateVersion must not be negative");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override public String eventType() { return AssetEventType.RESOURCE_SOLD.value(); }
  @Override public String aggregateType() { return "Asset"; }
  @Override public String aggregateId() { return Long.toString(assetId); }
}
