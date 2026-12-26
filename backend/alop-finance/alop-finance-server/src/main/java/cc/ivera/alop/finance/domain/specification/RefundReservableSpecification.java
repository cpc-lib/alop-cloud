package cc.ivera.alop.finance.domain.specification;

import cc.ivera.alop.finance.api.enums.RefundReservationStatus;
import cc.ivera.alop.finance.domain.refundreservation.RefundAmountReservation;
import java.math.BigDecimal;

public record RefundReservableSpecification(BigDecimal requestedAmount)
    implements Specification<RefundAmountReservation> {

  @Override
  public boolean isSatisfiedBy(RefundAmountReservation reservation) {
    return reservation != null
        && reservation.status == RefundReservationStatus.RESERVED
        && requestedAmount != null
        && requestedAmount.signum() > 0
        && requestedAmount.compareTo(reservation.reservedAmount) <= 0;
  }
}
