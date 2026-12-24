package com.company.alop.asset.application;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.company.alop.asset.api.enums.AssetStatus;
import com.company.alop.asset.application.assembler.AssetAssembler;
import com.company.alop.asset.application.command.CreateAssetCommand;
import com.company.alop.asset.application.command.CreateOfferingCommand;
import com.company.alop.asset.application.command.ScheduleRenovationCommand;
import com.company.alop.asset.application.query.Asset360View;
import com.company.alop.asset.application.query.GetAvailabilityQuery;
import com.company.alop.asset.application.query.SearchResourcesQuery;
import com.company.alop.asset.domain.asset.Asset;
import com.company.alop.asset.domain.listing.Listing;
import com.company.alop.asset.domain.listing.ListingStatus;
import com.company.alop.asset.domain.offering.Offering;
import com.company.alop.asset.domain.offering.OfferingStatus;
import com.company.alop.asset.domain.valuation.Valuation;
import com.company.alop.asset.domain.valuation.ValuationStatus;
import com.company.alop.asset.infrastructure.persistence.converter.AssetPersistenceConverter;
import com.company.alop.asset.infrastructure.persistence.entity.AssetEntity;
import com.company.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class AssetCommandsQueriesAssemblerTest {

  private static final Instant T0 = Instant.parse("2026-04-01T00:00:00Z");
  private static final Instant T1 = Instant.parse("2026-04-02T00:00:00Z");

  @Test
  void commandsAndQueriesValidateTenantAndIntervals() {
    CreateAssetCommand cmd = new CreateAssetCommand(
        10L, 1L, " A-001 ", " Tower A ", "BUILDING", "SELF_OWNED", "DIRECT", null);
    assertEquals("A-001", cmd.assetCode());
    assertThrows(IllegalArgumentException.class, () ->
        new CreateAssetCommand(0L, 1L, "A", "B", "BUILDING", "OWN", "DIRECT", null));
    assertThrows(IllegalArgumentException.class, () ->
        new CreateOfferingCommand(10L, 1L, "LEASE", "CNY", BigDecimal.ONE, null, null, T1, T0, null, null));
    assertThrows(IllegalArgumentException.class, () ->
        new ScheduleRenovationCommand(10L, "REN-1", 1L, T1, T0, "fix"));
    assertThrows(IllegalArgumentException.class, () ->
        new GetAvailabilityQuery(10L, 1L, T1, T0));

    SearchResourcesQuery search = new SearchResourcesQuery(10L, null, "  ", true, false, "  suite ");
    assertEquals(null, search.resourceType());
    assertEquals("suite", search.keyword());
  }

  @Test
  void assemblerFiltersResourcesByTenantAndAsset() {
    JdbcAssetRepository.AssetRecord asset = new JdbcAssetRepository.AssetRecord(
        1L, 100L, "A-1", "Tower", "BUILDING", "SELF", "DIRECT", "DRAFT", null, 0);
    JdbcAssetRepository.ResourceUnitRecord mine = new JdbcAssetRepository.ResourceUnitRecord(
        11L, 100L, 1L, null, "R-1", "Room 1", "ROOM", new BigDecimal("20"), 2, true, false, "AVAILABLE", "NOT_FOR_SALE", 0);
    JdbcAssetRepository.ResourceUnitRecord otherTenant = new JdbcAssetRepository.ResourceUnitRecord(
        12L, 200L, 1L, null, "R-2", "Room 2", "ROOM", new BigDecimal("20"), 2, true, false, "AVAILABLE", "NOT_FOR_SALE", 0);
    JdbcAssetRepository.ResourceUnitRecord otherAsset = new JdbcAssetRepository.ResourceUnitRecord(
        13L, 100L, 2L, null, "R-3", "Room 3", "ROOM", new BigDecimal("20"), 2, true, false, "AVAILABLE", "NOT_FOR_SALE", 0);

    Asset360View view = AssetAssembler.toAsset360(asset, List.of(mine, otherTenant, otherAsset));
    assertEquals(1, view.resources().size());
    assertEquals(11L, view.resources().get(0).id());
  }

  @Test
  void persistenceConverterRoundTripsAllEntities() {
    AssetEntity assetEntity = new AssetEntity(
        1L, 100L, "A-1", "Tower", "BUILDING", "SELF", "DIRECT", "FROZEN", null, 5);
    Asset asset = AssetPersistenceConverter.toDomain(assetEntity);
    assertEquals(AssetStatus.FROZEN, asset.status());

    Offering offering = new Offering(
        2L, 100L, 10L, "LEASE", "CNY", new BigDecimal("100"), null, new BigDecimal("80"),
        T0, T1, 60L, 240L, OfferingStatus.ACTIVE, 1);
    Offering roundTrippedOffering = AssetPersistenceConverter.toDomain(AssetPersistenceConverter.toEntity(offering));
    assertEquals(OfferingStatus.ACTIVE, roundTrippedOffering.status());
    assertEquals(offering.basePrice(), roundTrippedOffering.basePrice());

    Listing listing = Listing.reconstitute(
        3L, 100L, "LST-1", 10L, 2L, "APP", "Suite", ListingStatus.PUBLISHED, T0, null, 2);
    Listing roundTrippedListing = AssetPersistenceConverter.toDomain(AssetPersistenceConverter.toEntity(listing));
    assertEquals(ListingStatus.PUBLISHED, roundTrippedListing.status());
    assertEquals(2, roundTrippedListing.version());

    Valuation valuation = Valuation.reconstitute(
        4L, 100L, 1L, null, "VAL-1", "INCOME", new BigDecimal("999.00"), "CNY", "V", T0, T1,
        ValuationStatus.COMPLETED, 1);
    Valuation roundTrippedVal = AssetPersistenceConverter.toDomain(AssetPersistenceConverter.toEntity(valuation));
    assertEquals(ValuationStatus.COMPLETED, roundTrippedVal.status());
    assertTrue(roundTrippedVal.isValidAt(T0));
  }
}
