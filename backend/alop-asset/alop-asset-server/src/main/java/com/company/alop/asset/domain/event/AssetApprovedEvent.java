package com.company.alop.asset.domain.event;

import java.time.Instant;
import java.util.Objects;

public record AssetApprovedEvent(
    String eventId,
    long tenantId,
    long assetId,
    String assetCode,
    int aggregateVersion,
    Instant occurredAt) implements AssetDomainEvent {

  public static final String EVENT_TYPE = "asset.approved.v1";

  public AssetApprovedEvent {
    if (eventId == null || eventId.isBlank()) throw new IllegalArgumentException("eventId must not be blank");
    if (tenantId <= 0 || assetId <= 0) throw new IllegalArgumentException("identifiers must be positive");
    if (assetCode == null || assetCode.isBlank()) throw new IllegalArgumentException("assetCode must not be blank");
    if (aggregateVersion < 0) throw new IllegalArgumentException("aggregateVersion must not be negative");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override public String eventType() { return EVENT_TYPE; }
  @Override public String aggregateType() { return "Asset"; }
  @Override public String aggregateId() { return Long.toString(assetId); }
}
