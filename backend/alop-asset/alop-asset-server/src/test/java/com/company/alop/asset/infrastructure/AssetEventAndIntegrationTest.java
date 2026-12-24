package com.company.alop.asset.infrastructure;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.asset.domain.event.AssetApprovedEvent;
import com.company.alop.asset.domain.event.AssetValuatedEvent;
import com.company.alop.asset.domain.event.ListingPublishedEvent;
import com.company.alop.asset.domain.event.ParkingVehicleBoundEvent;
import com.company.alop.asset.domain.event.ResourceSoldEvent;
import com.company.alop.asset.domain.event.UtilityMeterReadingCorrectedEvent;
import com.company.alop.asset.domain.event.UtilityMeterReadingVerifiedEvent;
import com.company.alop.asset.infrastructure.integration.AssetIntegrationTask;
import com.company.alop.asset.infrastructure.integration.AssetIntegrationTaskStatus;
import com.company.alop.asset.infrastructure.integration.AssetIntegrationTaskType;
import com.company.alop.asset.infrastructure.mq.AssetEventEnvelope;
import com.company.alop.asset.infrastructure.mq.AssetEventPayloadBuilder;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class AssetEventAndIntegrationTest {

  private static final Instant NOW = Instant.parse("2026-05-01T08:00:00Z");

  @Test
  void eventPayloadBuilderSerializesAllDomainEvents() {
    AssetEventEnvelope approved = AssetEventPayloadBuilder.build(
        new AssetApprovedEvent("e1", 10L, 1L, "A-01", 1, NOW), "tr-1");
    assertEquals("asset.approved.v1", approved.eventType());
    assertTrue(approved.payloadJson().contains("\"assetCode\":\"A-01\""));

    AssetEventEnvelope valuated = AssetEventPayloadBuilder.build(
        new AssetValuatedEvent("e2", 10L, 1L, 2L, new BigDecimal("5000.50"), "CNY", 2, NOW), null);
    assertEquals("e2", valuated.traceId());
    assertTrue(valuated.payloadJson().contains("\"assessedAmount\":5000.50"));

    AssetEventEnvelope listed = AssetEventPayloadBuilder.build(
        new ListingPublishedEvent("e3", 10L, 3L, "LST-1", 11L, 21L, "WEB", 1, NOW), "tr-3");
    assertEquals("asset.listing.published.v1", listed.eventType());

    AssetEventEnvelope sold = AssetEventPayloadBuilder.build(
        new ResourceSoldEvent("e4", 10L, 1L, "A\"1", 11L, "LST-1", 99L, 3, NOW), "tr-4");
    assertEquals("asset.resource.sold.v1", sold.eventType());
    assertTrue(sold.payloadJson().contains("A\\\"1"));

    AssetEventEnvelope verified = AssetEventPayloadBuilder.build(
        new UtilityMeterReadingVerifiedEvent("e5", 10L, 5L, 6L, new BigDecimal("12.3"), 1, NOW), "tr-5");
    assertEquals("asset.utility-meter.reading-verified.v1", verified.eventType());

    AssetEventEnvelope corrected = AssetEventPayloadBuilder.build(
        new UtilityMeterReadingCorrectedEvent("e6", 10L, 5L, 6L, 7L, new BigDecimal("-1.5"), 2, NOW), "tr-6");
    assertEquals("asset.utility-meter.reading-corrected.v1", corrected.eventType());

    AssetEventEnvelope parking = AssetEventPayloadBuilder.build(
        new ParkingVehicleBoundEvent("e7", 10L, 8L, "ABC-123", 1, NOW), "tr-7");
    assertEquals("asset.parking.vehicle-bound.v1", parking.eventType());
  }

  @Test
  void integrationTaskTransitionsAreStrictlyGuarded() {
    AssetIntegrationTask task = new AssetIntegrationTask(
        1L, 10L, "idem-1", AssetIntegrationTaskType.PUBLISH_LISTING_INDEX,
        "{\"listingId\":1}", AssetIntegrationTaskStatus.PENDING, 0, null, NOW, NOW);

    assertThrows(IllegalStateException.class, () -> task.markCompleted(NOW));

    AssetIntegrationTask processing = task.markProcessing(NOW.plusSeconds(1));
    assertEquals(AssetIntegrationTaskStatus.PROCESSING, processing.status());
    assertEquals(1, processing.attempts());

    AssetIntegrationTask failed = processing.markFailed("timeout", NOW.plusSeconds(2));
    assertEquals(AssetIntegrationTaskStatus.FAILED, failed.status());
    assertEquals("timeout", failed.lastError());

    AssetIntegrationTask retried = failed.markProcessing(NOW.plusSeconds(3));
    assertEquals(2, retried.attempts());

    AssetIntegrationTask completed = retried.markCompleted(NOW.plusSeconds(4));
    assertEquals(AssetIntegrationTaskStatus.COMPLETED, completed.status());
    assertEquals(null, completed.lastError());
    assertThrows(IllegalStateException.class, () -> completed.markProcessing(NOW.plusSeconds(5)));
  }
}
