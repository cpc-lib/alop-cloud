package com.company.alop.asset.domain.model;

import java.time.Instant;
import java.util.Objects;

/** Half-open business interval: [start, end). */
public record ScheduleInterval(Instant start, Instant end) {
  public ScheduleInterval {
    Objects.requireNonNull(start, "start must not be null");
    Objects.requireNonNull(end, "end must not be null");
    if (!end.isAfter(start)) {
      throw new IllegalArgumentException("end must be after start");
    }
  }

  public boolean overlaps(ScheduleInterval other) {
    Objects.requireNonNull(other, "other must not be null");
    return start.isBefore(other.end()) && end.isAfter(other.start());
  }
}
