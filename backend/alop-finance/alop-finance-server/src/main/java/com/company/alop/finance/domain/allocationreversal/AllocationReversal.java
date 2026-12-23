package com.company.alop.finance.domain.allocationreversal;

import com.company.alop.finance.domain.model.FinanceErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.time.Instant;

public record AllocationReversal(
    long id,
    long tenantId,
    long originalAllocationId,
    BigDecimal reversalAmount,
    String reason,
    long operatorId,
    Instant reversedAt) {

  public AllocationReversal {
    if (id <= 0 || tenantId <= 0 || originalAllocationId <= 0 || operatorId <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (reversalAmount == null || reversalAmount.signum() <= 0 || reversalAmount.scale() > 2) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    if (reason == null || reason.isBlank()) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    reason = reason.trim();
  }

  public static AllocationReversal create(
      long id, long tenantId, long originalAllocationId, BigDecimal reversalAmount,
      String reason, long operatorId, Instant reversedAt) {
    return new AllocationReversal(id, tenantId, originalAllocationId, reversalAmount, reason, operatorId, reversedAt);
  }
}
