package com.company.alop.ownersettlement.domain.model;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Objects;

/** Monetary value object normalized to scale 2 with HALF_UP rounding ({@code DECIMAL(18,2)}). */
public record MoneyAmount(BigDecimal value) implements Comparable<MoneyAmount> {

  public static final int SCALE = 2;
  public static final MoneyAmount ZERO = new MoneyAmount(BigDecimal.ZERO);

  public MoneyAmount {
    Objects.requireNonNull(value, "value must not be null");
    value = value.setScale(SCALE, RoundingMode.HALF_UP);
  }

  public static MoneyAmount of(BigDecimal raw) {
    return raw == null ? ZERO : new MoneyAmount(raw);
  }

  public static MoneyAmount of(String raw) {
    return raw == null || raw.isBlank() ? ZERO : new MoneyAmount(new BigDecimal(raw.trim()));
  }

  public MoneyAmount add(MoneyAmount other) {
    Objects.requireNonNull(other, "other must not be null");
    return new MoneyAmount(this.value.add(other.value));
  }

  public MoneyAmount subtract(MoneyAmount other) {
    Objects.requireNonNull(other, "other must not be null");
    return new MoneyAmount(this.value.subtract(other.value));
  }

  public MoneyAmount multiplyRate(BigDecimal rate) {
    Objects.requireNonNull(rate, "rate must not be null");
    return new MoneyAmount(this.value.multiply(rate));
  }

  public MoneyAmount negate() {
    return new MoneyAmount(this.value.negate());
  }

  public boolean isNegative() {
    return this.value.signum() < 0;
  }

  public boolean isZero() {
    return this.value.signum() == 0;
  }

  @Override
  public int compareTo(MoneyAmount other) {
    return this.value.compareTo(other.value);
  }

  @Override
  public String toString() {
    return value.toPlainString();
  }
}
