package com.company.alop.asset.domain.event;

import java.time.Instant;
import java.util.Objects;

public record ListingPublishedEvent(
    String eventId,
    long tenantId,
    long listingId,
    String listingNo,
    long resourceUnitId,
    long offeringId,
    String channel,
    int aggregateVersion,
    Instant occurredAt) implements AssetDomainEvent {

  public static final String EVENT_TYPE = "asset.listing.published.v1";

  public ListingPublishedEvent {
    if (eventId == null || eventId.isBlank()) throw new IllegalArgumentException("eventId must not be blank");
    if (tenantId <= 0 || listingId <= 0 || resourceUnitId <= 0 || offeringId <= 0) {
      throw new IllegalArgumentException("identifiers must be positive");
    }
    if (listingNo == null || listingNo.isBlank()) throw new IllegalArgumentException("listingNo must not be blank");
    if (channel == null || channel.isBlank()) throw new IllegalArgumentException("channel must not be blank");
    if (aggregateVersion < 0) throw new IllegalArgumentException("aggregateVersion must not be negative");
    Objects.requireNonNull(occurredAt, "occurredAt must not be null");
  }

  @Override public String eventType() { return EVENT_TYPE; }
  @Override public String aggregateType() { return "Listing"; }
  @Override public String aggregateId() { return Long.toString(listingId); }
}
