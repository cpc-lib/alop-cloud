package com.company.alop.asset.domain.service;

import com.company.alop.asset.api.enums.ResourceSaleStatus;
import com.company.alop.asset.domain.conflictgroup.ResourceConflictGroup;
import com.company.alop.asset.domain.model.ScheduleInterval;
import com.company.alop.asset.domain.occupancy.AvailabilityWindow;
import com.company.alop.asset.domain.occupancy.OccupancyProjection;
import com.company.alop.asset.domain.policy.ConflictGroupPolicy;
import com.company.alop.asset.domain.policy.ReusabilityPolicy;
import com.company.alop.asset.domain.resourceunit.ResourceUnit;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Pure domain service evaluating ResourceUnit availability against conflict groups and occupancy projections.
 */
public final class AvailabilityEvaluationDomainService {

  public AvailabilityWindow evaluate(
      ResourceUnit resource,
      ScheduleInterval requested,
      ResourceConflictGroup conflictGroup,
      Collection<OccupancyProjection> projections) {
    Objects.requireNonNull(resource, "resource must not be null");
    Objects.requireNonNull(requested, "requested must not be null");
    if (resource.saleStatus() == ResourceSaleStatus.SOLD
        || resource.saleStatus() == ResourceSaleStatus.SALE_RESERVED) {
      return new AvailabilityWindow(
          resource.tenantId(), resource.id(), requested, false, "RESOURCE_NOT_AVAILABLE", List.of());
    }
    if (!resource.isReservable()) {
      return new AvailabilityWindow(
          resource.tenantId(), resource.id(), requested, false, "RESOURCE_NOT_AVAILABLE", List.of());
    }
    Set<Long> scope = ConflictGroupPolicy.effectiveConflictScope(conflictGroup, resource.tenantId(), resource.id());
    List<ScheduleInterval> blocking = projections == null
        ? List.of()
        : projections.stream()
            .filter(p -> p.tenantId() == resource.tenantId())
            .filter(p -> scope.contains(p.resourceUnitId()))
            .filter(p -> p.blocksAvailability(requested))
            .map(OccupancyProjection::interval)
            .toList();
    boolean reusable = ReusabilityPolicy.isReusable(resource, requested, scope, projections);
    if (!reusable) {
      return new AvailabilityWindow(
          resource.tenantId(), resource.id(), requested, false, "CONFLICT_OCCUPANCY_OVERLAP", blocking);
    }
    return new AvailabilityWindow(resource.tenantId(), resource.id(), requested, true, "AVAILABLE", List.of());
  }
}
