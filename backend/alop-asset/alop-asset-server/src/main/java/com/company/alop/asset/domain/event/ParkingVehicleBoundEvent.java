package com.company.alop.asset.domain.event;

import com.company.alop.asset.api.event.AssetEventType;
import java.time.Instant;
import java.util.Objects;

public record ParkingVehicleBoundEvent(
    String eventId,
    long tenantId,
    long resourceUnitId,
    String plateNo,
    int aggregateVersion,
    Instant occurredAt) implements AssetDomainEvent {

  public ParkingVehicleBoundEvent {
    if (eventId == null || eventId.isBlank()) throw new IllegalArgumentException("eventId must not be blank");
    if (tenantId <= 0 || resourceUnitId <= 0) {
      throw new IllegalArgumentException("identifiers must be positive");
    }
    if (plateNo == null || plateNo.isBlank()) throw new IllegalArgumentException("plateNo must not be blank");
    if (aggregateVersion < 0) throw new IllegalArgumentException("aggregateVersion must not be negative");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override public String eventType() { return AssetEventType.PARKING_VEHICLE_BOUND.value(); }
  @Override public String aggregateType() { return "ParkingSpaceProfile"; }
  @Override public String aggregateId() { return Long.toString(resourceUnitId); }
}
