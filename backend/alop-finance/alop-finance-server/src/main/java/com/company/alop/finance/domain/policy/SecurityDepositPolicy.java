package com.company.alop.finance.domain.policy;

import com.company.alop.finance.api.enums.SecurityDepositStatus;
import com.company.alop.finance.domain.model.FinanceErrors;
import com.company.alop.finance.domain.securitydeposit.SecurityDepositAccount;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;

public final class SecurityDepositPolicy {

  private SecurityDepositPolicy() {}

  public static void validateDeduction(SecurityDepositAccount account, BigDecimal amount) {
    if (account == null) {
      throw new BusinessException(FinanceErrors.NOT_FOUND);
    }
    if (account.status != SecurityDepositStatus.PAID && account.status != SecurityDepositStatus.PARTIALLY_DEDUCTED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    if (amount == null || amount.signum() <= 0 || amount.scale() > 2) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    if (amount.compareTo(account.availableBalance) > 0) {
      throw new BusinessException(FinanceErrors.DEPOSIT_BALANCE_INSUFFICIENT);
    }
  }

  public static void validateSettlement(SecurityDepositAccount account, BigDecimal deductionTotal, boolean refundRemaining) {
    if (account == null) {
      throw new BusinessException(FinanceErrors.NOT_FOUND);
    }
    if (account.status == SecurityDepositStatus.CLOSED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    if (deductionTotal == null || deductionTotal.signum() < 0) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    if (deductionTotal.compareTo(account.availableBalance) > 0) {
      throw new BusinessException(FinanceErrors.DEPOSIT_BALANCE_INSUFFICIENT);
    }
    if (!refundRemaining && account.availableBalance.subtract(deductionTotal).signum() < 0) {
      throw new BusinessException(FinanceErrors.DEPOSIT_BALANCE_INSUFFICIENT);
    }
  }
}
