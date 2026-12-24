package com.company.alop.asset.domain.occupancy;

import com.company.alop.asset.domain.model.ScheduleInterval;
import java.util.Objects;

/**
 * Read-side occupancy projection used by {@code alop-asset} for availability and reusability checks.
 * Reservation and Occupancy ownership remain in {@code alop-reservation} (ADR-023).
 */
public record OccupancyProjection(
    long id,
    long tenantId,
    long resourceUnitId,
    OccupancySourceType sourceType,
    long sourceId,
    ScheduleInterval interval,
    OccupancyStatus status) {

  public OccupancyProjection {
    if (id <= 0 || tenantId <= 0 || resourceUnitId <= 0 || sourceId <= 0) {
      throw new IllegalArgumentException("identifiers must be positive");
    }
    Objects.requireNonNull(sourceType, "sourceType must not be null");
    Objects.requireNonNull(interval, "interval must not be null");
    Objects.requireNonNull(status, "status must not be null");
  }

  public boolean isActive() {
    return status == OccupancyStatus.ACTIVE;
  }

  public boolean overlaps(ScheduleInterval requested) {
    Objects.requireNonNull(requested, "requested must not be null");
    return interval.overlaps(requested);
  }

  public boolean blocksAvailability(ScheduleInterval requested) {
    return isActive() && overlaps(requested);
  }
}
