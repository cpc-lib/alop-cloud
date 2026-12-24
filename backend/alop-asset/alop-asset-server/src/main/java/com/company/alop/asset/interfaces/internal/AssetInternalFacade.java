package com.company.alop.asset.interfaces.internal;

import com.company.alop.asset.api.client.AssetClient;
import com.company.alop.asset.application.assembler.AssetAssembler;
import com.company.alop.asset.application.query.GetAvailabilityQuery;
import com.company.alop.asset.application.query.ResourceAvailabilityView;
import com.company.alop.asset.application.service.AssetHierarchyService;
import com.company.alop.asset.infrastructure.client.LocalAssetClient;
import java.sql.SQLException;
import java.util.List;
import java.util.Objects;

/**
 * Internal facade exposing validated, tenant-scoped Asset operations for internal adapters.
 */
public final class AssetInternalFacade {

  private final AssetHierarchyService hierarchyService;
  private final AssetClient localClient;

  public AssetInternalFacade(AssetHierarchyService hierarchyService) {
    this.hierarchyService = Objects.requireNonNull(hierarchyService, "hierarchyService must not be null");
    this.localClient = new LocalAssetClient(hierarchyService);
  }

  public List<AssetClient.VerifiedReservationItemView> verifyReservationItems(
      long tenantId, List<AssetClient.VerifyReservationItem> items) {
    if (tenantId <= 0 || items == null || items.isEmpty()) {
      throw new IllegalArgumentException("tenantId and non-empty items are required");
    }
    return localClient.verifyReservationItems(tenantId, items);
  }

  public List<AssetClient.SaleVerifyItemView> verifySaleItems(long tenantId, List<Long> resourceUnitIds) {
    if (tenantId <= 0 || resourceUnitIds == null || resourceUnitIds.isEmpty()) {
      throw new IllegalArgumentException("tenantId and non-empty resourceUnitIds are required");
    }
    return localClient.verifySaleItems(tenantId, resourceUnitIds);
  }

  public ResourceAvailabilityView checkAvailability(GetAvailabilityQuery query) throws SQLException {
    Objects.requireNonNull(query, "query must not be null");
    AssetHierarchyService.AvailabilityResult result = hierarchyService.checkAvailability(
        query.tenantId(), query.resourceUnitId(), query.startTime(), query.endTime());
    return AssetAssembler.toAvailabilityView(query.tenantId(), query.resourceUnitId(), result);
  }
}
