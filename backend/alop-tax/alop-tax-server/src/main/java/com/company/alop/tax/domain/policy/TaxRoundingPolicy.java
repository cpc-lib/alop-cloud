package com.company.alop.tax.domain.policy;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.Locale;
import java.util.Objects;

/**
 * Authoritative rounding policy per DDL-CONTRACT Money &amp; Rounding Policy (HALF_UP, 2dp money,
 * 8dp rate intermediate precision, aggregate sums rounded once at the end).
 */
public final class TaxRoundingPolicy {

  public static final int MONEY_SCALE = 2;
  public static final int RATE_SCALE = 8;
  public static final RoundingMode ROUNDING_MODE = RoundingMode.HALF_UP;

  private TaxRoundingPolicy() {
  }

  public static BigDecimal roundMoney(BigDecimal value) {
    Objects.requireNonNull(value, "money value must not be null");
    return value.setScale(MONEY_SCALE, ROUNDING_MODE);
  }

  public static BigDecimal normalizeRate(BigDecimal rate) {
    Objects.requireNonNull(rate, "tax rate must not be null");
    if (rate.signum() < 0) {
      throw new IllegalArgumentException("tax rate must not be negative");
    }
    return rate.setScale(RATE_SCALE, ROUNDING_MODE);
  }

  /**
   * Aggregates unrounded row amounts and applies a single final HALF_UP rounding to 2 decimals.
   */
  public static BigDecimal sumAndRoundOnce(Collection<BigDecimal> unroundedAmounts) {
    Objects.requireNonNull(unroundedAmounts, "unroundedAmounts must not be null");
    BigDecimal sum = BigDecimal.ZERO;
    for (BigDecimal amount : unroundedAmounts) {
      if (amount != null) {
        sum = sum.add(amount);
      }
    }
    return roundMoney(sum);
  }

  public static String normalizeCurrency(String currency) {
    if (currency == null || currency.trim().length() != 3) {
      throw new IllegalArgumentException("currency must be a 3-letter ISO-4217 code");
    }
    String normalized = currency.trim().toUpperCase(Locale.ROOT);
    for (int i = 0; i < normalized.length(); i++) {
      char c = normalized.charAt(i);
      if (c < 'A' || c > 'Z') {
        throw new IllegalArgumentException("currency must contain only ASCII letters");
      }
    }
    return normalized;
  }
}
