package com.company.alop.reservation.domain.model;

import java.time.Instant;
import java.util.Objects;

public record TimeSlot(Instant start, Instant end) {

  public TimeSlot {
    Objects.requireNonNull(start, "start must not be null");
    Objects.requireNonNull(end, "end must not be null");
    if (!end.isAfter(start)) {
      throw new IllegalArgumentException("end must be after start");
    }
  }

  public boolean overlaps(TimeSlot other) {
    Objects.requireNonNull(other, "other must not be null");
    return start.isBefore(other.end) && end.isAfter(other.start);
  }
}
