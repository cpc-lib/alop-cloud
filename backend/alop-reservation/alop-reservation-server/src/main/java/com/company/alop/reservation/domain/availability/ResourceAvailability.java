package com.company.alop.reservation.domain.availability;

import com.company.alop.reservation.domain.model.TimeSlot;
import java.util.List;
import java.util.Objects;

public record ResourceAvailability(long resourceUnitId, List<TimeSlot> occupiedSlots) {

  public ResourceAvailability {
    if (resourceUnitId <= 0) {
      throw new IllegalArgumentException("resourceUnitId must be positive");
    }
    occupiedSlots = List.copyOf(occupiedSlots == null ? List.of() : occupiedSlots);
  }

  public boolean canReserve(TimeSlot requested) {
    Objects.requireNonNull(requested, "requested must not be null");
    return occupiedSlots.stream().noneMatch(requested::overlaps);
  }
}
