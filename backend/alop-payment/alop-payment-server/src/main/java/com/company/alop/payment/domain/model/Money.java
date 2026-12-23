package com.company.alop.payment.domain.model;

import java.math.BigDecimal;
import java.util.Locale;

public record Money(BigDecimal amount, String currency) {
  public Money {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) < 0 || amount.scale() > 2) {
      throw new IllegalArgumentException("amount must be non-negative with at most two decimals");
    }
    if (currency == null || currency.trim().length() != 3) {
      throw new IllegalArgumentException("currency must be a three-letter ISO-4217 code");
    }
    amount = amount.setScale(2);
    currency = currency.trim().toUpperCase(Locale.ROOT);
  }

  public boolean isZero() { return amount.compareTo(BigDecimal.ZERO) == 0; }

  public Money add(Money other) {
    requireCurrency(other);
    return new Money(amount.add(other.amount), currency);
  }

  public Money subtract(Money other) {
    requireCurrency(other);
    BigDecimal result = amount.subtract(other.amount);
    if (result.compareTo(BigDecimal.ZERO) < 0) {
      throw new PaymentDomainException("MONEY_NEGATIVE", "money result cannot be negative");
    }
    return new Money(result, currency);
  }

  public void requireCurrency(Money other) {
    if (other == null || !currency.equals(other.currency)) {
      throw new PaymentDomainException("PAYMENT_CURRENCY_MISMATCH", "currencies must match");
    }
  }

  public void requireExact(Money other) {
    requireCurrency(other);
    if (amount.compareTo(other.amount) != 0) {
      throw new PaymentDomainException("PAYMENT_AMOUNT_MISMATCH", "amounts must match exactly");
    }
  }
}
