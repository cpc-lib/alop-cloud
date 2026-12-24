package com.company.alop.asset.domain.occupancy;

import com.company.alop.asset.domain.model.ScheduleInterval;
import java.util.List;
import java.util.Objects;

public record AvailabilityWindow(
    long tenantId,
    long resourceUnitId,
    ScheduleInterval requested,
    boolean available,
    String reason,
    List<ScheduleInterval> blockingIntervals) {

  public AvailabilityWindow {
    if (tenantId <= 0 || resourceUnitId <= 0) {
      throw new IllegalArgumentException("identifiers must be positive");
    }
    Objects.requireNonNull(requested, "requested must not be null");
    if (reason == null || reason.isBlank()) {
      throw new IllegalArgumentException("reason must not be blank");
    }
    blockingIntervals = blockingIntervals == null ? List.of() : List.copyOf(blockingIntervals);
  }
}
