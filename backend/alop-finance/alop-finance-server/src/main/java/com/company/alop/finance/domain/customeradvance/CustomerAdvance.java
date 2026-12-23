package com.company.alop.finance.domain.customeradvance;

import com.company.alop.finance.domain.model.FinanceErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.math.RoundingMode;

public class CustomerAdvance {

  public enum Status { OPEN, PARTIALLY_USED, USED, REFUNDED }

  public long id;
  public long tenantId;
  public long customerId;
  public long collectionId;
  public String currency;
  public BigDecimal originalAmount;
  public BigDecimal availableAmount;
  public Status status;

  public static CustomerAdvance create(
      long id, long tenantId, long customerId, long collectionId, String currency, BigDecimal amount) {
    if (id <= 0 || tenantId <= 0 || customerId <= 0 || collectionId <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    CustomerAdvance a = new CustomerAdvance();
    a.id = id; a.tenantId = tenantId; a.customerId = customerId; a.collectionId = collectionId;
    a.currency = currency == null ? "CNY" : currency.trim().toUpperCase();
    a.originalAmount = scale(amount); a.availableAmount = scale(amount); a.status = Status.OPEN;
    return a;
  }

  public void use(BigDecimal amount) {
    if (status == Status.REFUNDED || status == Status.USED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    BigDecimal v = normalizePositive(amount);
    if (v.compareTo(availableAmount) > 0) {
      throw new BusinessException(FinanceErrors.DEPOSIT_BALANCE_INSUFFICIENT);
    }
    availableAmount = scale(availableAmount.subtract(v));
    status = availableAmount.signum() == 0 ? Status.USED : Status.PARTIALLY_USED;
  }

  public void reverseUse(BigDecimal amount) {
    BigDecimal v = normalizePositive(amount);
    if (availableAmount.add(v).compareTo(originalAmount) > 0) {
      throw new BusinessException(FinanceErrors.ALLOCATION_EXCEEDS);
    }
    availableAmount = scale(availableAmount.add(v));
    status = availableAmount.compareTo(originalAmount) == 0 ? Status.OPEN : Status.PARTIALLY_USED;
  }

  public void markRefunded() {
    if (availableAmount.signum() <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    availableAmount = scale(BigDecimal.ZERO);
    status = Status.REFUNDED;
  }

  private static BigDecimal normalizePositive(BigDecimal value) {
    if (value == null || value.signum() <= 0 || value.scale() > 2) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    return scale(value);
  }

  private static BigDecimal scale(BigDecimal value) {
    return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
  }
}
