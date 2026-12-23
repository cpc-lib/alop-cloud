package com.company.alop.reservation.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.Objects;

public record HoldPolicy(Instant expiresAt, boolean depositRequired, BigDecimal depositAmount) {

  public HoldPolicy {
    if (expiresAt == null) {
      throw new IllegalArgumentException("expiresAt must not be null");
    }
    Objects.requireNonNull(depositAmount, "depositAmount must not be null");
    if (depositAmount.signum() < 0) {
      throw new IllegalArgumentException("depositAmount must not be negative");
    }
    if (!depositRequired && depositAmount.signum() != 0) {
      throw new IllegalArgumentException("depositAmount must be zero when deposit is not required");
    }
    depositAmount = depositAmount.setScale(2, RoundingMode.HALF_UP);
  }

  public boolean expiresAfter(Instant now) {
    Objects.requireNonNull(now, "now must not be null");
    return expiresAt.isAfter(now);
  }
}
