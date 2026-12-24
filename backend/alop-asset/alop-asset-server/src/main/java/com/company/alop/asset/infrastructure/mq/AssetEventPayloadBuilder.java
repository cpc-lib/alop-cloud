package com.company.alop.asset.infrastructure.mq;

import com.company.alop.asset.domain.event.AssetApprovedEvent;
import com.company.alop.asset.domain.event.AssetDomainEvent;
import com.company.alop.asset.domain.event.AssetValuatedEvent;
import com.company.alop.asset.domain.event.ListingPublishedEvent;
import com.company.alop.asset.domain.event.ParkingVehicleBoundEvent;
import com.company.alop.asset.domain.event.ResourceSoldEvent;
import com.company.alop.asset.domain.event.UtilityMeterReadingCorrectedEvent;
import com.company.alop.asset.domain.event.UtilityMeterReadingVerifiedEvent;
import java.util.Objects;

/**
 * Deterministic JSON envelope serializer for Asset domain events.
 */
public final class AssetEventPayloadBuilder {

  public static final String EVENT_VERSION = "1.0";

  private AssetEventPayloadBuilder() { }

  public static AssetEventEnvelope build(AssetDomainEvent event, String traceId) {
    Objects.requireNonNull(event, "event must not be null");
    String resolvedTraceId = (traceId == null || traceId.isBlank()) ? event.eventId() : traceId.trim();
    String dataJson = switch (event) {
      case AssetApprovedEvent e ->
          "{\"assetId\":" + e.assetId() + ",\"assetCode\":\"" + escape(e.assetCode()) + "\"}";
      case AssetValuatedEvent e ->
          "{\"assetId\":" + e.assetId() + ",\"valuationId\":" + e.valuationId()
              + ",\"assessedAmount\":" + e.assessedAmount().toPlainString()
              + ",\"currency\":\"" + escape(e.currency()) + "\"}";
      case ListingPublishedEvent e ->
          "{\"listingId\":" + e.listingId() + ",\"listingNo\":\"" + escape(e.listingNo())
              + "\",\"resourceUnitId\":" + e.resourceUnitId()
              + ",\"offeringId\":" + e.offeringId()
              + ",\"channel\":\"" + escape(e.channel()) + "\"}";
      case ResourceSoldEvent e ->
          "{\"assetId\":" + e.assetId() + ",\"assetCode\":\"" + escape(e.assetCode())
              + "\",\"resourceUnitId\":" + e.resourceUnitId()
              + ",\"listingNo\":\"" + escape(e.listingNo())
              + "\",\"buyerCustomerId\":" + (e.buyerCustomerId() == null ? "null" : e.buyerCustomerId()) + "}";
      case UtilityMeterReadingVerifiedEvent e ->
          "{\"meterId\":" + e.meterId() + ",\"readingId\":" + e.readingId()
              + ",\"consumption\":" + e.consumption().toPlainString() + "}";
      case UtilityMeterReadingCorrectedEvent e ->
          "{\"meterId\":" + e.meterId() + ",\"originalReadingId\":" + e.originalReadingId()
              + ",\"correctedReadingId\":" + e.correctedReadingId()
              + ",\"delta\":" + e.delta().toPlainString() + "}";
      case ParkingVehicleBoundEvent e ->
          "{\"resourceUnitId\":" + e.resourceUnitId()
              + ",\"plateNo\":\"" + escape(e.plateNo()) + "\"}";
    };
    String json = "{\"eventId\":\"" + escape(event.eventId())
        + "\",\"eventType\":\"" + escape(event.eventType())
        + "\",\"eventVersion\":\"" + EVENT_VERSION
        + "\",\"aggregateType\":\"" + escape(event.aggregateType())
        + "\",\"aggregateId\":\"" + escape(event.aggregateId())
        + "\",\"aggregateVersion\":" + event.aggregateVersion()
        + ",\"tenantId\":\"" + event.tenantId()
        + "\",\"traceId\":\"" + escape(resolvedTraceId)
        + "\",\"occurredAt\":\"" + event.occurredAt()
        + "\",\"data\":" + dataJson + "}";
    return new AssetEventEnvelope(
        event.eventId(),
        event.eventType(),
        EVENT_VERSION,
        event.aggregateType(),
        event.aggregateId(),
        event.aggregateVersion(),
        event.tenantId(),
        resolvedTraceId,
        event.occurredAt(),
        json);
  }

  private static String escape(String value) {
    return value == null ? "" : value.replace("\\", "\\\\").replace("\"", "\\\"");
  }
}
