package com.company.alop.asset.application.assembler;

import com.company.alop.asset.application.query.Asset360View;
import com.company.alop.asset.application.query.ResourceAvailabilityView;
import com.company.alop.asset.application.query.ResourceSummaryView;
import com.company.alop.asset.application.service.AssetHierarchyService;
import com.company.alop.asset.domain.occupancy.AvailabilityWindow;
import com.company.alop.asset.domain.resourceunit.ResourceUnit;
import com.company.alop.asset.infrastructure.persistence.repository.JdbcAssetRepository;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Stateless assembler mapping domain/persistence models into application read views.
 */
public final class AssetAssembler {

  private AssetAssembler() { }

  public static ResourceSummaryView toResourceSummary(JdbcAssetRepository.ResourceUnitRecord record) {
    Objects.requireNonNull(record, "record must not be null");
    return new ResourceSummaryView(
        record.id(),
        record.tenantId(),
        record.assetId(),
        record.spaceId(),
        record.resourceCode(),
        record.resourceName(),
        record.resourceType(),
        record.area(),
        record.capacity(),
        record.rentable(),
        record.sellable(),
        record.physicalStatus(),
        record.saleStatus(),
        record.version());
  }

  public static ResourceSummaryView toResourceSummary(ResourceUnit unit) {
    Objects.requireNonNull(unit, "unit must not be null");
    return new ResourceSummaryView(
        unit.id(),
        unit.tenantId(),
        unit.assetId(),
        unit.spaceId(),
        unit.code(),
        unit.name(),
        unit.type(),
        unit.area(),
        unit.capacity(),
        unit.rentable(),
        unit.sellable(),
        unit.physicalStatus().name(),
        unit.saleStatus().name(),
        unit.version());
  }

  public static Asset360View toAsset360(
      JdbcAssetRepository.AssetRecord asset,
      List<JdbcAssetRepository.ResourceUnitRecord> resources) {
    Objects.requireNonNull(asset, "asset must not be null");
    List<ResourceSummaryView> resourceViews = resources == null
        ? List.of()
        : resources.stream()
            .filter(r -> r.tenantId() == asset.tenantId() && r.assetId() == asset.id())
            .map(AssetAssembler::toResourceSummary)
            .toList();
    return new Asset360View(
        asset.id(),
        asset.tenantId(),
        asset.assetCode(),
        asset.assetName(),
        asset.assetType(),
        asset.ownershipType(),
        asset.operationMode(),
        asset.status(),
        asset.managementTeamId(),
        asset.version(),
        resourceViews);
  }

  public static ResourceAvailabilityView toAvailabilityView(
      long tenantId, long resourceUnitId, AssetHierarchyService.AvailabilityResult result) {
    Objects.requireNonNull(result, "result must not be null");
    return new ResourceAvailabilityView(
        tenantId, resourceUnitId, result.available(), result.reason(), result.checkedResourceIds());
  }

  public static ResourceAvailabilityView toAvailabilityView(AvailabilityWindow window, Set<Long> checkedIds) {
    Objects.requireNonNull(window, "window must not be null");
    return new ResourceAvailabilityView(
        window.tenantId(),
        window.resourceUnitId(),
        window.available(),
        window.reason(),
        checkedIds == null ? Set.of(window.resourceUnitId()) : checkedIds);
  }
}
