package com.company.alop.finance.domain.refundreservation;

import com.company.alop.finance.domain.model.FinanceErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;

public record RefundReservationTarget(String targetType, long targetId, BigDecimal reservedAmount) {

  public RefundReservationTarget {
    if (targetType == null || targetType.isBlank() || targetId <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (!"ALLOCATION".equals(targetType) && !"CUSTOMER_ADVANCE".equals(targetType)) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (reservedAmount == null || reservedAmount.signum() <= 0 || reservedAmount.scale() > 2) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    targetType = targetType.trim().toUpperCase();
  }
}
