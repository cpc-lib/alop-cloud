package com.company.alop.finance.domain.model;

import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Money value object with two-decimal precision and non-negative invariant. */
public record Money(BigDecimal amount) implements Comparable<Money> {

  public Money {
    if (amount == null || amount.scale() > 2) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    amount = amount.setScale(2, RoundingMode.HALF_UP);
  }

  public static Money of(BigDecimal amount) {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) < 0) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    return new Money(amount);
  }

  public static Money positive(BigDecimal amount) {
    if (amount == null || amount.compareTo(BigDecimal.ZERO) <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    return new Money(amount);
  }

  public static Money zero() {
    return new Money(BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP));
  }

  public Money add(Money other) {
    return new Money(amount.add(other.amount));
  }

  public Money subtract(Money other) {
    if (amount.compareTo(other.amount) < 0) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    return new Money(amount.subtract(other.amount));
  }

  public boolean isZero() {
    return amount.compareTo(BigDecimal.ZERO) == 0;
  }

  public boolean isPositive() {
    return amount.compareTo(BigDecimal.ZERO) > 0;
  }

  @Override
  public int compareTo(Money other) {
    return amount.compareTo(other.amount);
  }
}
