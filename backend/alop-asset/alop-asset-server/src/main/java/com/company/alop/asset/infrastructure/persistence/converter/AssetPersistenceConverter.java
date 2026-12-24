package com.company.alop.asset.infrastructure.persistence.converter;

import com.company.alop.asset.api.enums.AssetStatus;
import com.company.alop.asset.api.enums.ResourcePhysicalStatus;
import com.company.alop.asset.api.enums.ResourceSaleStatus;
import com.company.alop.asset.domain.asset.Asset;
import com.company.alop.asset.domain.listing.Listing;
import com.company.alop.asset.domain.listing.ListingStatus;
import com.company.alop.asset.domain.offering.Offering;
import com.company.alop.asset.domain.offering.OfferingStatus;
import com.company.alop.asset.domain.resourceunit.ResourceUnit;
import com.company.alop.asset.domain.space.Space;
import com.company.alop.asset.domain.valuation.Valuation;
import com.company.alop.asset.domain.valuation.ValuationStatus;
import com.company.alop.asset.infrastructure.persistence.entity.AssetEntity;
import com.company.alop.asset.infrastructure.persistence.entity.ListingEntity;
import com.company.alop.asset.infrastructure.persistence.entity.OfferingEntity;
import com.company.alop.asset.infrastructure.persistence.entity.ResourceUnitEntity;
import com.company.alop.asset.infrastructure.persistence.entity.SpaceEntity;
import com.company.alop.asset.infrastructure.persistence.entity.ValuationEntity;
import com.company.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
import java.util.Objects;

/**
 * Bidirectional converters between persistence entities/records and Asset domain models.
 */
public final class AssetPersistenceConverter {

  private AssetPersistenceConverter() { }

  public static AssetEntity toEntity(JdbcAssetRepository.AssetRecord record) {
    Objects.requireNonNull(record, "record must not be null");
    return new AssetEntity(
        record.id(), record.tenantId(), record.assetCode(), record.assetName(),
        record.assetType(), record.ownershipType(), record.operationMode(),
        record.status(), record.managementTeamId(), record.version());
  }

  public static Asset toDomain(AssetEntity entity) {
    Objects.requireNonNull(entity, "entity must not be null");
    Asset asset = Asset.draft(entity.id(), entity.tenantId(), entity.assetCode(), entity.assetName());
    AssetStatus target = AssetStatus.valueOf(entity.status());
    advanceAssetStatus(asset, target);
    return asset;
  }

  public static Space toDomain(SpaceEntity entity) {
    Objects.requireNonNull(entity, "entity must not be null");
    return new Space(
        entity.id(), entity.tenantId(), entity.assetId(), entity.parentSpaceId(),
        entity.spaceCode(), entity.spaceName(), entity.spaceType(), entity.levelNo());
  }

  public static ResourceUnit toDomain(ResourceUnitEntity entity) {
    Objects.requireNonNull(entity, "entity must not be null");
    return new ResourceUnit(
        entity.id(), entity.tenantId(), entity.assetId(), entity.spaceId(),
        entity.resourceCode(), entity.resourceName(), entity.resourceType(),
        entity.area(), entity.capacity(), entity.rentable(), entity.sellable(),
        ResourcePhysicalStatus.valueOf(entity.physicalStatus()),
        ResourceSaleStatus.valueOf(entity.saleStatus()),
        entity.version());
  }

  public static ResourceUnit toDomain(JdbcAssetRepository.ResourceUnitRecord record) {
    Objects.requireNonNull(record, "record must not be null");
    return new ResourceUnit(
        record.id(), record.tenantId(), record.assetId(), record.spaceId(),
        record.resourceCode(), record.resourceName(), record.resourceType(),
        record.area(), record.capacity(), record.rentable(), record.sellable(),
        ResourcePhysicalStatus.valueOf(record.physicalStatus()),
        ResourceSaleStatus.valueOf(record.saleStatus()),
        record.version());
  }

  public static ResourceUnitEntity toEntity(ResourceUnit unit) {
    Objects.requireNonNull(unit, "unit must not be null");
    return new ResourceUnitEntity(
        unit.id(), unit.tenantId(), unit.assetId(), unit.spaceId(),
        unit.code(), unit.name(), unit.type(),
        unit.area(), unit.capacity(), unit.rentable(), unit.sellable(),
        unit.physicalStatus().name(), unit.saleStatus().name(), unit.version());
  }

  public static Offering toDomain(OfferingEntity entity) {
    Objects.requireNonNull(entity, "entity must not be null");
    return new Offering(
        entity.id(), entity.tenantId(), entity.resourceUnitId(), entity.offeringType(),
        entity.currency(), entity.basePrice(), entity.guidancePrice(), entity.minimumPrice(),
        entity.validFrom(), entity.validTo(), entity.minDurationMinutes(), entity.maxDurationMinutes(),
        OfferingStatus.valueOf(entity.status()), entity.version());
  }

  public static Offering toDomain(JdbcAssetRepository.OfferingRecord record) {
    Objects.requireNonNull(record, "record must not be null");
    return new Offering(
        record.id(), record.tenantId(), record.resourceUnitId(), record.offeringType(),
        record.currency(), record.basePrice(), record.guidancePrice(), record.minimumPrice(),
        record.validFrom(), record.validTo(), record.minDurationMinutes(), record.maxDurationMinutes(),
        OfferingStatus.valueOf(record.status()), 0);
  }

  public static OfferingEntity toEntity(Offering offering) {
    Objects.requireNonNull(offering, "offering must not be null");
    return new OfferingEntity(
        offering.id(), offering.tenantId(), offering.resourceUnitId(), offering.offeringType(),
        offering.currency(), offering.basePrice(), offering.guidancePrice(), offering.minimumPrice(),
        offering.validFrom(), offering.validTo(), offering.minDurationMinutes(), offering.maxDurationMinutes(),
        offering.status().name(), offering.version());
  }

  public static Listing toDomain(ListingEntity entity) {
    Objects.requireNonNull(entity, "entity must not be null");
    return Listing.reconstitute(
        entity.id(), entity.tenantId(), entity.listingNo(), entity.resourceUnitId(),
        entity.offeringId(), entity.channel(), entity.title(),
        ListingStatus.valueOf(entity.status()), entity.publishedAt(), entity.unpublishedAt(),
        entity.version());
  }

  public static ListingEntity toEntity(Listing listing) {
    Objects.requireNonNull(listing, "listing must not be null");
    return new ListingEntity(
        listing.id(), listing.tenantId(), listing.listingNo(), listing.resourceUnitId(),
        listing.offeringId(), listing.channel(), listing.title(),
        listing.status().name(), listing.publishedAt(), listing.unpublishedAt(),
        listing.version());
  }

  public static Valuation toDomain(ValuationEntity entity) {
    Objects.requireNonNull(entity, "entity must not be null");
    return Valuation.reconstitute(
        entity.id(), entity.tenantId(), entity.assetId(), entity.resourceUnitId(),
        entity.valuationNo(), entity.valuationMethod(), entity.assessedAmount(),
        entity.currency(), entity.valuator(), entity.valuatedAt(), entity.validUntil(),
        ValuationStatus.valueOf(entity.status()), entity.version());
  }

  public static ValuationEntity toEntity(Valuation valuation) {
    Objects.requireNonNull(valuation, "valuation must not be null");
    return new ValuationEntity(
        valuation.id(), valuation.tenantId(), valuation.assetId(), valuation.resourceUnitId(),
        valuation.valuationNo(), valuation.valuationMethod(), valuation.assessedAmount(),
        valuation.currency(), valuation.valuator(), valuation.valuatedAt(), valuation.validUntil(),
        valuation.status().name(), valuation.version());
  }

  private static void advanceAssetStatus(Asset asset, AssetStatus target) {
    switch (target) {
      case DRAFT -> { }
      case PENDING_APPROVAL -> asset.submit();
      case REJECTED -> {
        asset.submit();
        asset.reject();
      }
      case APPROVED -> {
        asset.submit();
        asset.approve();
      }
      case VALUATING -> {
        asset.submit();
        asset.approve();
        asset.startValuation();
      }
      case VALUATED -> {
        asset.submit();
        asset.approve();
        asset.startValuation();
        asset.completeValuation();
      }
      case OPERATING -> {
        asset.submit();
        asset.approve();
        asset.startValuation();
        asset.completeValuation();
        asset.activate();
      }
      case FROZEN -> {
        asset.submit();
        asset.approve();
        asset.startValuation();
        asset.completeValuation();
        asset.activate();
        asset.freeze();
      }
      case ARCHIVED -> {
        asset.submit();
        asset.approve();
        asset.startValuation();
        asset.completeValuation();
        asset.activate();
        asset.archive();
      }
    }
  }
}
