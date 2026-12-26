package cc.ivera.alop.finance.domain.policy;

import cc.ivera.alop.finance.api.enums.RefundReservationStatus;
import cc.ivera.alop.finance.domain.model.FinanceErrors;
import cc.ivera.alop.finance.domain.refundreservation.RefundAmountReservation;
import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;

public final class RefundReservationPolicy {

  private RefundReservationPolicy() {}

  public static void validateConfirm(RefundAmountReservation reservation, BigDecimal amount) {
    if (reservation == null) {
      throw new BusinessException(FinanceErrors.NOT_FOUND);
    }
    if (reservation.status != RefundReservationStatus.RESERVED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    if (amount == null || amount.signum() <= 0 || amount.scale() > 2
        || amount.compareTo(reservation.reservedAmount) > 0) {
      throw new BusinessException(FinanceErrors.REFUND_RESERVATION_INVALID);
    }
  }

  public static void validateRelease(RefundAmountReservation reservation) {
    if (reservation == null) {
      throw new BusinessException(FinanceErrors.NOT_FOUND);
    }
    if (reservation.status != RefundReservationStatus.RESERVED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
  }

  public static void keepReservedOnUnknown(RefundAmountReservation reservation) {
    if (reservation == null) {
      throw new BusinessException(FinanceErrors.NOT_FOUND);
    }
    if (reservation.status != RefundReservationStatus.RESERVED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
  }
}
