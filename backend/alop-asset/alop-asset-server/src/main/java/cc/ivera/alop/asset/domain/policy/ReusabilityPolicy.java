package cc.ivera.alop.asset.domain.policy;

import cc.ivera.alop.asset.api.enums.ResourcePhysicalStatus;
import cc.ivera.alop.asset.api.enums.ResourceSaleStatus;
import cc.ivera.alop.asset.domain.model.ScheduleInterval;
import cc.ivera.alop.asset.domain.occupancy.OccupancyProjection;
import cc.ivera.alop.asset.domain.resourceunit.ResourceUnit;
import java.util.Collection;
import java.util.Objects;
import java.util.Set;

/**
 * SPEC Section 11 closure condition: a ResourceUnit is reusable only if it is not
 * SOLD/SALE_RESERVED/FROZEN/RENOVATING/MAINTENANCE and has no conflicting active occupancy
 * across itself or its conflict group scope.
 */
public final class ReusabilityPolicy {

  private ReusabilityPolicy() { }

  public static boolean isReusable(
      ResourceUnit resource,
      ScheduleInterval targetPeriod,
      Set<Long> conflictScopeIds,
      Collection<OccupancyProjection> projections) {
    Objects.requireNonNull(resource, "resource must not be null");
    Objects.requireNonNull(targetPeriod, "targetPeriod must not be null");
    if (resource.saleStatus() == ResourceSaleStatus.SOLD
        || resource.saleStatus() == ResourceSaleStatus.SALE_RESERVED) {
      return false;
    }
    if (resource.physicalStatus() != ResourcePhysicalStatus.AVAILABLE) {
      return false;
    }
    if (!resource.rentable()) {
      return false;
    }
    Set<Long> scope = (conflictScopeIds == null || conflictScopeIds.isEmpty())
        ? Set.of(resource.id())
        : conflictScopeIds;
    if (projections == null || projections.isEmpty()) {
      return true;
    }
    return projections.stream()
        .filter(p -> p.tenantId() == resource.tenantId())
        .filter(p -> scope.contains(p.resourceUnitId()))
        .noneMatch(p -> p.blocksAvailability(targetPeriod));
  }
}
