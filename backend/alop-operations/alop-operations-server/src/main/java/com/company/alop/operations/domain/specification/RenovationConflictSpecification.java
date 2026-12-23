package com.company.alop.operations.domain.specification;

import com.company.alop.operations.domain.model.TimeWindow;
import com.company.alop.operations.domain.renovation.RenovationOrder;
import java.time.Instant;
import java.util.Objects;

/** Selects renovation orders overlapping a given resource schedule window. */
public class RenovationConflictSpecification implements Specification<RenovationOrder> {

  private final Instant windowStart;
  private final Instant windowEnd;

  public RenovationConflictSpecification(Instant windowStart, Instant windowEnd) {
    this.windowStart = Objects.requireNonNull(windowStart, "windowStart must not be null");
    this.windowEnd = Objects.requireNonNull(windowEnd, "windowEnd must not be null");
  }

  @Override
  public boolean isSatisfiedBy(RenovationOrder candidate) {
    return candidate != null && candidate.isActive()
        && candidate.window().overlaps(new TimeWindow(windowStart, windowEnd));
  }
}
