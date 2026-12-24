package com.company.alop.ownersettlement.domain.settlementrule;

import java.math.BigDecimal;
import java.util.Objects;

/** Tier definition for {@code TIERED_PERCENTAGE} rules. */
public record RuleTier(BigDecimal upToAmount, BigDecimal commissionRate) {

  public RuleTier {
    if (upToAmount != null && upToAmount.signum() <= 0) {
      throw new IllegalArgumentException("upToAmount must be positive when specified");
    }
    Objects.requireNonNull(commissionRate, "commissionRate must not be null");
    if (commissionRate.signum() < 0 || commissionRate.compareTo(BigDecimal.ONE) > 0) {
      throw new IllegalArgumentException("commissionRate must be between 0 and 1");
    }
  }

  public boolean covers(BigDecimal grossAmount) {
    return upToAmount == null || grossAmount.compareTo(upToAmount) <= 0;
  }
}
