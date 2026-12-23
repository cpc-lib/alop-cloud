package com.company.alop.finance.domain.accounting;

import com.company.alop.finance.api.enums.AccountingDirection;
import com.company.alop.finance.domain.model.FinanceErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;

public record AccountingLine(
    long id,
    String accountCode,
    AccountingDirection direction,
    BigDecimal amount,
    String currency) {

  public AccountingLine {
    if (id <= 0 || accountCode == null || accountCode.isBlank() || direction == null) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    if (currency == null || currency.trim().length() != 3) {
      throw new BusinessException(FinanceErrors.CURRENCY_MISMATCH);
    }
    accountCode = accountCode.trim().toUpperCase();
    currency = currency.trim().toUpperCase();
  }
}
