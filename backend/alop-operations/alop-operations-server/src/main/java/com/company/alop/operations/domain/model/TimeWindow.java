package com.company.alop.operations.domain.model;

import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Objects;

/** Half-open [start, end) interval used for schedule conflict detection. */
public record TimeWindow(Instant start, Instant end) {

  public TimeWindow {
    Objects.requireNonNull(start, "start must not be null");
    Objects.requireNonNull(end, "end must not be null");
    if (!start.isBefore(end)) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
  }

  /** Conflict formula: existing.start &lt; new.end &amp;&amp; existing.end &gt; new.start. */
  public boolean overlaps(TimeWindow other) {
    Objects.requireNonNull(other, "other must not be null");
    return start.isBefore(other.end) && end.isAfter(other.start);
  }
}
