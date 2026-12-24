package com.company.alop.asset.application.saga;

import com.company.alop.asset.application.service.AssetHierarchyService;
import com.company.alop.framework.common.error.BusinessException;
import java.sql.SQLException;
import java.time.Clock;
import java.util.Objects;

/**
 * Lock-free saga coordinator for reserving a sellable ResourceUnit and confirming sale transfer,
 * with optimistic-CAS compensation on failure.
 */
public final class ResourceSaleCoordinator {

  private final AssetHierarchyService hierarchyService;
  private final Clock clock;

  public ResourceSaleCoordinator(AssetHierarchyService hierarchyService, Clock clock) {
    this.hierarchyService = Objects.requireNonNull(hierarchyService, "hierarchyService must not be null");
    this.clock = Objects.requireNonNull(clock, "clock must not be null");
  }

  public ResourceSaleSagaState reserve(
      String sagaId, long tenantId, long resourceUnitId, String listingNo, int expectedVersion)
      throws SQLException {
    hierarchyService.reserveResourceForSale(tenantId, resourceUnitId, expectedVersion);
    return new ResourceSaleSagaState(
        sagaId, tenantId, resourceUnitId, listingNo, expectedVersion + 1,
        ResourceSaleSagaStatus.RESERVED, null, clock.instant());
  }

  public ResourceSaleSagaState confirmSold(ResourceSaleSagaState current, Long buyerCustomerId)
      throws SQLException {
    Objects.requireNonNull(current, "current must not be null");
    if (current.status() != ResourceSaleSagaStatus.RESERVED) {
      throw new IllegalStateException("INVALID_SAGA_STATE_TRANSITION");
    }
    var snapshot = hierarchyService.markResourceSold(
        current.tenantId(), current.resourceUnitId(), current.expectedVersion(),
        current.listingNo(), buyerCustomerId);
    return new ResourceSaleSagaState(
        current.sagaId(), current.tenantId(), current.resourceUnitId(), current.listingNo(),
        snapshot.newVersion(), ResourceSaleSagaStatus.SOLD_CONFIRMED, null, clock.instant());
  }

  public ResourceSaleSagaState compensateRelease(ResourceSaleSagaState current, String reason)
      throws SQLException {
    Objects.requireNonNull(current, "current must not be null");
    if (current.status() != ResourceSaleSagaStatus.RESERVED) {
      return current;
    }
    try {
      hierarchyService.releaseResourceFromSale(
          current.tenantId(), current.resourceUnitId(), current.expectedVersion());
      return new ResourceSaleSagaState(
          current.sagaId(), current.tenantId(), current.resourceUnitId(), current.listingNo(),
          current.expectedVersion() + 1, ResourceSaleSagaStatus.COMPENSATED, reason, clock.instant());
    } catch (BusinessException ex) {
      return new ResourceSaleSagaState(
          current.sagaId(), current.tenantId(), current.resourceUnitId(), current.listingNo(),
          current.expectedVersion(), ResourceSaleSagaStatus.FAILED, ex.error().code(), clock.instant());
    }
  }
}
