package com.company.alop.asset.domain.event;

import java.time.Instant;

/**
 * Base contract for domain events produced by the Asset bounded context.
 */
public sealed interface AssetDomainEvent permits
    AssetApprovedEvent,
    AssetValuatedEvent,
    ListingPublishedEvent,
    ResourceSoldEvent,
    UtilityMeterReadingVerifiedEvent,
    UtilityMeterReadingCorrectedEvent,
    ParkingVehicleBoundEvent {

  String eventId();

  String eventType();

  long tenantId();

  String aggregateType();

  String aggregateId();

  int aggregateVersion();

  Instant occurredAt();
}
