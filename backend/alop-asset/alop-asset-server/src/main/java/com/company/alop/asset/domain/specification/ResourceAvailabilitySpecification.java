package com.company.alop.asset.domain.specification;

import com.company.alop.asset.domain.model.ScheduleInterval;
import com.company.alop.asset.domain.resourceunit.ResourceUnit;
import java.util.Collection;

public final class ResourceAvailabilitySpecification {
  private ResourceAvailabilitySpecification() { }

  public static boolean isSatisfiedBy(
      ResourceUnit resource, ScheduleInterval requested,
      Collection<ScheduleInterval> resourceIntervals,
      Collection<ScheduleInterval> conflictScopeIntervals) {
    if (!resource.isReservable()) return false;
    return !hasOverlap(requested, resourceIntervals) && !hasOverlap(requested, conflictScopeIntervals);
  }

  private static boolean hasOverlap(ScheduleInterval requested, Collection<ScheduleInterval> intervals) {
    return intervals != null && intervals.stream().anyMatch(requested::overlaps);
  }
}
