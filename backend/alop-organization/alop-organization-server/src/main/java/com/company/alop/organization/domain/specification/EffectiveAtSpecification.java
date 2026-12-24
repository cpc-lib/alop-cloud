package com.company.alop.organization.domain.specification;

import com.company.alop.organization.domain.model.EffectiveWindow;
import java.time.Instant;

/**
 * Specification evaluating whether an {@link EffectiveWindow} is active at a given instant.
 */
public final class EffectiveAtSpecification {

  private EffectiveAtSpecification() {
  }

  public static boolean isSatisfiedBy(EffectiveWindow window, Instant now) {
    return window != null && now != null && window.isEffectiveAt(now);
  }
}
