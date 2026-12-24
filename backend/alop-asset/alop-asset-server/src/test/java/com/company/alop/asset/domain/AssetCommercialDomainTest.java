package com.company.alop.asset.domain;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.asset.api.enums.ResourcePhysicalStatus;
import com.company.alop.asset.api.enums.ResourceSaleStatus;
import com.company.alop.asset.domain.event.ListingPublishedEvent;
import com.company.alop.asset.domain.listing.Listing;
import com.company.alop.asset.domain.listing.ListingStatus;
import com.company.alop.asset.domain.offering.Offering;
import com.company.alop.asset.domain.offering.OfferingStatus;
import com.company.alop.asset.domain.resourceunit.ResourceUnit;
import com.company.alop.asset.domain.service.ListingPublicationDomainService;
import com.company.alop.asset.domain.valuation.Valuation;
import com.company.alop.asset.domain.valuation.ValuationStatus;
import java.math.BigDecimal;
import java.time.Instant;
import org.junit.jupiter.api.Test;

class AssetCommercialDomainTest {

  private static final Instant T0 = Instant.parse("2026-01-01T00:00:00Z");
  private static final Instant T1 = Instant.parse("2026-01-02T00:00:00Z");
  private static final Instant T2 = Instant.parse("2026-02-01T00:00:00Z");

  @Test
  void valuationLifecycleAndValidityWindow() {
    Valuation val = Valuation.draft(1L, 100L, 10L, null, "VAL-001", "DCF",
        new BigDecimal("1000000.00"), "CNY", "AppraiserA");
    assertEquals(ValuationStatus.DRAFT, val.status());
    assertFalse(val.isValidAt(T1));

    val.complete(new BigDecimal("1200000.00"), T0, T2);
    assertEquals(ValuationStatus.COMPLETED, val.status());
    assertEquals(1, val.version());
    assertTrue(val.isValidAt(T1));
    assertFalse(val.isValidAt(T2.plusSeconds(1)));

    assertThrows(IllegalStateException.class, val::cancel);
    val.supersede();
    assertEquals(ValuationStatus.SUPERSEDED, val.status());
    assertFalse(val.isValidAt(T1));
  }

  @Test
  void valuationRejectsInvalidWindowAndAmounts() {
    assertThrows(IllegalArgumentException.class, () ->
        Valuation.draft(1L, 100L, 10L, null, "VAL-002", "DCF", BigDecimal.ZERO, "CNY", "A"));
    Valuation val = Valuation.draft(1L, 100L, 10L, null, "VAL-003", "DCF",
        new BigDecimal("500.00"), "CNY", "A");
    assertThrows(IllegalArgumentException.class, () ->
        val.complete(new BigDecimal("500.00"), T1, T0));
  }

  @Test
  void offeringEnforcesPriceDurationAndStateRules() {
    Offering offering = new Offering(
        2L, 100L, 20L, "LEASE", "CNY",
        new BigDecimal("100.00"), new BigDecimal("120.00"), new BigDecimal("90.00"),
        T0, T2, 60L, 1440L, OfferingStatus.DRAFT, 0);

    assertEquals(new BigDecimal("120.00"), offering.authoritativePrice());
    assertFalse(offering.isActiveAt(T1, T1.plusSeconds(3600)));

    offering.activate();
    assertEquals(OfferingStatus.ACTIVE, offering.status());
    assertTrue(offering.isActiveAt(T1, T1.plusSeconds(7200)));
    assertFalse(offering.isActiveAt(T1, T1.plusSeconds(1800))); // below minDuration
    assertFalse(offering.isActiveAt(T0.minusSeconds(60), T1)); // before validFrom
    assertTrue(offering.meetsMinimumPrice(new BigDecimal("90.00")));
    assertFalse(offering.meetsMinimumPrice(new BigDecimal("89.99")));

    offering.pause();
    assertEquals(OfferingStatus.PAUSED, offering.status());
    assertThrows(IllegalStateException.class, offering::pause);
    offering.close();
    assertEquals(OfferingStatus.CLOSED, offering.status());
    assertThrows(IllegalStateException.class, offering::activate);
  }

  @Test
  void offeringRejectsMinimumAboveAuthoritativePrice() {
    assertThrows(IllegalArgumentException.class, () -> new Offering(
        3L, 100L, 20L, "LEASE", "CNY",
        new BigDecimal("100.00"), null, new BigDecimal("150.00"),
        T0, T2, null, null, OfferingStatus.DRAFT, 0));
  }

  @Test
  void listingPublicationDomainServiceHappyPathAndGuards() {
    ResourceUnit unit = new ResourceUnit(
        20L, 100L, 10L, null, "R-101", "Room 101", "ROOM",
        new BigDecimal("50.0"), 4, true, false,
        ResourcePhysicalStatus.AVAILABLE, ResourceSaleStatus.NOT_FOR_SALE, 0);
    Offering offering = new Offering(
        2L, 100L, 20L, "LEASE", "CNY",
        new BigDecimal("100.00"), null, new BigDecimal("80.00"),
        T0, T2, null, null, OfferingStatus.ACTIVE, 1);
    Listing listing = Listing.draft(5L, 100L, "LST-001", 20L, 2L, "WEB", "Room 101");

    ListingPublicationDomainService svc = new ListingPublicationDomainService();
    ListingPublishedEvent event = svc.publish(listing, offering, unit, "evt-1", T1);

    assertEquals(ListingStatus.PUBLISHED, listing.status());
    assertEquals(1, listing.version());
    assertEquals("asset.listing.published.v1", event.eventType());
    assertEquals(5L, event.listingId());

    // Cannot publish again when already PUBLISHED
    assertThrows(IllegalStateException.class, () -> listing.publish(T1, offering, unit));

    // Tenant isolation guard
    Listing otherTenantListing = Listing.draft(6L, 200L, "LST-002", 20L, 2L, "WEB", "Cross Tenant");
    assertThrows(IllegalStateException.class, () -> otherTenantListing.publish(T1, offering, unit));

    // Sold resource cannot be published
    ResourceUnit soldUnit = new ResourceUnit(
        20L, 100L, 10L, null, "R-101", "Room 101", "ROOM",
        new BigDecimal("50.0"), 4, true, true,
        ResourcePhysicalStatus.AVAILABLE, ResourceSaleStatus.SOLD, 2);
    Listing draftListing = Listing.draft(7L, 100L, "LST-003", 20L, 2L, "WEB", "Sold Room");
    assertThrows(IllegalStateException.class, () -> draftListing.publish(T1, offering, soldUnit));

    listing.unpublish(T1.plusSeconds(3600));
    assertEquals(ListingStatus.UNPUBLISHED, listing.status());
    listing.archive();
    assertEquals(ListingStatus.ARCHIVED, listing.status());
    assertThrows(IllegalStateException.class, listing::archive);
  }
}
