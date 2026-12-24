package com.company.alop.asset.infrastructure.client;

import com.company.alop.asset.api.client.AssetClient;
import com.company.alop.asset.application.service.AssetHierarchyService;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Objects;

/**
 * In-process implementation of {@link AssetClient} delegating directly to {@link AssetHierarchyService}.
 */
public final class LocalAssetClient implements AssetClient {

  private final AssetHierarchyService hierarchyService;

  public LocalAssetClient(AssetHierarchyService hierarchyService) {
    this.hierarchyService = Objects.requireNonNull(hierarchyService, "hierarchyService must not be null");
  }

  @Override
  public List<VerifiedReservationItemView> verifyReservationItems(
      long tenantId, List<VerifyReservationItem> items) {
    List<AssetHierarchyService.ReservationVerifyItemCmd> cmds = items.stream()
        .map(i -> new AssetHierarchyService.ReservationVerifyItemCmd(
            i.resourceUnitId(), i.offeringId(), i.startTime(), i.endTime()))
        .toList();
    try {
      return hierarchyService.verifyReservationItems(tenantId, cmds).stream()
          .map(v -> new VerifiedReservationItemView(
              v.resourceUnitId(), v.offeringId(), v.authoritativePrice(),
              v.currency(), v.conflictPeerResourceIds()))
          .toList();
    } catch (SQLException ex) {
      throw new IllegalStateException("ASSET_VERIFICATION_FAILED", ex);
    }
  }

  @Override
  public List<SaleVerifyItemView> verifySaleItems(long tenantId, List<Long> resourceUnitIds) {
    try {
      return hierarchyService.verifySaleItems(tenantId, resourceUnitIds).stream()
          .map(v -> new SaleVerifyItemView(
              v.resourceUnitId(), v.assetId(), v.resourceCode(), v.area(),
              v.saleStatus(), v.version(), v.conflictPeerResourceIds()))
          .toList();
    } catch (SQLException ex) {
      throw new IllegalStateException("ASSET_SALE_VERIFICATION_FAILED", ex);
    }
  }

  @Override
  public AvailabilityView checkAvailability(
      long tenantId, long resourceUnitId, Instant startTime, Instant endTime) {
    try {
      AssetHierarchyService.AvailabilityResult res =
          hierarchyService.checkAvailability(tenantId, resourceUnitId, startTime, endTime);
      return new AvailabilityView(res.available(), res.reason(), res.checkedResourceIds());
    } catch (SQLException ex) {
      throw new IllegalStateException("ASSET_AVAILABILITY_CHECK_FAILED", ex);
    }
  }
}
