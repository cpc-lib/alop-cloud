package com.company.alop.ownersettlement.domain.model;

import java.time.LocalDate;
import java.util.Objects;

/**
 * Half-open date interval {@code [start, end)} where {@code end == null} means open-ended.
 * Overlap formula (INV-OS-6): {@code existing.start < new.end AND existing.end > new.start}.
 */
public record DateRange(LocalDate start, LocalDate end) {

  public DateRange {
    Objects.requireNonNull(start, "start must not be null");
    if (end != null && !end.isAfter(start)) {
      throw new IllegalArgumentException("end must be strictly after start for [start, end)");
    }
  }

  public boolean contains(LocalDate date) {
    if (date == null) {
      return false;
    }
    boolean afterOrEqualStart = !date.isBefore(start);
    boolean beforeEnd = end == null || date.isBefore(end);
    return afterOrEqualStart && beforeEnd;
  }

  public boolean overlaps(DateRange other) {
    Objects.requireNonNull(other, "other must not be null");
    boolean thisStartsBeforeOtherEnds = other.end == null || this.start.isBefore(other.end);
    boolean otherStartsBeforeThisEnds = this.end == null || other.start.isBefore(this.end);
    return thisStartsBeforeOtherEnds && otherStartsBeforeThisEnds;
  }
}
