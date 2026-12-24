package com.company.alop.organization.domain.model;

import java.time.Instant;
import java.util.Objects;

/**
 * Half-open effective time window {@code [effectiveFrom, effectiveTo)}.
 * A {@code null} {@code effectiveTo} represents an open-ended interval.
 */
public record EffectiveWindow(Instant effectiveFrom, Instant effectiveTo) {

  public EffectiveWindow {
    Objects.requireNonNull(effectiveFrom, "effectiveFrom must not be null");
    if (effectiveTo != null && !effectiveTo.isAfter(effectiveFrom)) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_INVALID_INPUT,
          "effectiveTo must be strictly after effectiveFrom");
    }
  }

  public static EffectiveWindow startingAt(Instant from) {
    return new EffectiveWindow(from, null);
  }

  public static EffectiveWindow between(Instant from, Instant to) {
    return new EffectiveWindow(from, to);
  }

  public boolean isEffectiveAt(Instant instant) {
    Objects.requireNonNull(instant, "instant must not be null");
    if (instant.isBefore(effectiveFrom)) {
      return false;
    }
    return effectiveTo == null || instant.isBefore(effectiveTo);
  }

  public boolean overlaps(EffectiveWindow other) {
    Objects.requireNonNull(other, "other must not be null");
    boolean thisEndsBeforeOtherStarts =
        this.effectiveTo != null && !this.effectiveTo.isAfter(other.effectiveFrom);
    boolean otherEndsBeforeThisStarts =
        other.effectiveTo != null && !other.effectiveTo.isAfter(this.effectiveFrom);
    return !thisEndsBeforeOtherStarts && !otherEndsBeforeThisStarts;
  }

  public EffectiveWindow closeAt(Instant end) {
    Objects.requireNonNull(end, "end must not be null");
    if (!end.isAfter(effectiveFrom)) {
      throw new OrganizationDomainException(
          OrganizationErrorCode.ORG_INVALID_INPUT,
          "Closing instant must be strictly after effectiveFrom");
    }
    if (effectiveTo != null && !end.isBefore(effectiveTo)) {
      return this;
    }
    return new EffectiveWindow(effectiveFrom, end);
  }
}
