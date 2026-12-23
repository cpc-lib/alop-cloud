package com.company.alop.agreement.domain.model;

import java.time.Instant;
import java.util.Objects;

/** Half-open effective/lease interval {@code [start, end)}. */
public record AgreementPeriod(Instant start, Instant end) {

  public AgreementPeriod {
    Objects.requireNonNull(start, "start must not be null");
    Objects.requireNonNull(end, "end must not be null");
    if (!start.isBefore(end)) {
      throw new IllegalArgumentException("Agreement period start must be before end");
    }
  }

  public boolean contains(Instant instant) {
    return instant != null && !instant.isBefore(start) && instant.isBefore(end);
  }

  public boolean overlaps(AgreementPeriod other) {
    return other != null && start.isBefore(other.end) && other.start.isBefore(end);
  }

  public static boolean overlaps(Instant aStart, Instant aEnd, Instant bStart, Instant bEnd) {
    return aStart != null && aEnd != null && bStart != null && bEnd != null
        && aStart.isBefore(bEnd) && bStart.isBefore(aEnd);
  }
}
