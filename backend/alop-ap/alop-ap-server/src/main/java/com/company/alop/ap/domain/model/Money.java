package com.company.alop.ap.domain.model;

import java.math.BigDecimal;
import java.util.Locale;
import java.util.Objects;

/** Immutable DECIMAL(18,2) money value with an ISO-4217 currency. */
public record Money(BigDecimal amount, String currency) {
  public Money {
    Objects.requireNonNull(amount, "amount must not be null");
    if (amount.scale() > 2 || amount.precision() > 18) {
      throw new IllegalArgumentException("amount must fit DECIMAL(18,2)");
    }
    if (currency == null || currency.isBlank() || currency.trim().length() != 3) {
      throw new IllegalArgumentException("currency must be an ISO-4217 code");
    }
    amount = amount.setScale(2);
    currency = currency.trim().toUpperCase(Locale.ROOT);
  }

  public static Money of(String currency, String amount) {
    return new Money(new BigDecimal(amount), currency);
  }

  public Money add(Money other) {
    requireSameCurrency(other);
    return new Money(amount.add(other.amount), currency);
  }

  public Money subtract(Money other) {
    requireSameCurrency(other);
    return new Money(amount.subtract(other.amount), currency);
  }

  public boolean isPositive() {
    return amount.signum() > 0;
  }

  public boolean isNegative() {
    return amount.signum() < 0;
  }

  public boolean isZero() {
    return amount.signum() == 0;
  }

  public int compareTo(Money other) {
    requireSameCurrency(other);
    return amount.compareTo(other.amount);
  }

  private void requireSameCurrency(Money other) {
    Objects.requireNonNull(other, "money must not be null");
    if (!currency.equals(other.currency)) {
      throw new ApDomainException("AP_CURRENCY_MISMATCH", "money currencies must match");
    }
  }
}
