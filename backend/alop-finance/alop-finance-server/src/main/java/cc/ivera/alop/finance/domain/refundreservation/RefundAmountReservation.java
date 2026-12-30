package cc.ivera.alop.finance.domain.refundreservation;

import cc.ivera.alop.finance.api.enums.RefundReservationStatus;
import cc.ivera.alop.finance.domain.model.FinanceErrors;
import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

public class RefundAmountReservation {

  public long id;
  public long tenantId;
  public String reservationNo;
  public String refundRequestId;
  public long paymentOrderId;
  public long originalPaymentTransactionId;
  public long customerId;
  public String currency;
  public BigDecimal requestedAmount;
  public BigDecimal reservedAmount;
  public BigDecimal confirmedAmount;
  public RefundReservationStatus status;
  public Instant expireAt;
  public int version;
  public transient int persistedVersion;
  public final List<RefundReservationTarget> targets = new ArrayList<>();

  public static RefundAmountReservation reserve(
      long id, long tenantId, String reservationNo, String refundRequestId, long paymentOrderId,
      long originalPaymentTransactionId, long customerId, String currency,
      BigDecimal requestedAmount, BigDecimal reservedAmount, Instant expireAt,
      List<RefundReservationTarget> targets) {
    if (id <= 0 || tenantId <= 0 || paymentOrderId <= 0 || originalPaymentTransactionId <= 0 || customerId <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (reservationNo == null || reservationNo.isBlank() || refundRequestId == null || refundRequestId.isBlank()) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (requestedAmount == null || requestedAmount.signum() <= 0 || requestedAmount.scale() > 2
        || reservedAmount == null || reservedAmount.signum() <= 0 || reservedAmount.scale() > 2
        || reservedAmount.compareTo(requestedAmount) > 0) {
      throw new BusinessException(FinanceErrors.REFUND_RESERVATION_INVALID);
    }
    if (targets == null || targets.isEmpty()) {
      throw new BusinessException(FinanceErrors.REFUND_RESERVATION_INVALID);
    }
    BigDecimal targetSum = targets.stream()
        .map(RefundReservationTarget::reservedAmount)
        .reduce(BigDecimal.ZERO, BigDecimal::add);
    if (targetSum.compareTo(reservedAmount) != 0) {
      throw new BusinessException(FinanceErrors.REFUND_RESERVATION_INVALID);
    }
    RefundAmountReservation r = new RefundAmountReservation();
    r.id = id; r.tenantId = tenantId; r.reservationNo = reservationNo.trim();
    r.refundRequestId = refundRequestId.trim(); r.paymentOrderId = paymentOrderId;
    r.originalPaymentTransactionId = originalPaymentTransactionId; r.customerId = customerId;
    r.currency = currency == null ? "CNY" : currency.trim().toUpperCase();
    r.requestedAmount = scale(requestedAmount); r.reservedAmount = scale(reservedAmount);
    r.confirmedAmount = scale(BigDecimal.ZERO); r.status = RefundReservationStatus.RESERVED;
    r.expireAt = expireAt; r.version = 0; r.persistedVersion = 0; r.targets.addAll(targets);
    return r;
  }

  public static RefundAmountReservation rehydrate(
      long id, long tenantId, String reservationNo, String refundRequestId, long paymentOrderId,
      long originalPaymentTransactionId, long customerId, String currency,
      BigDecimal requestedAmount, BigDecimal reservedAmount, BigDecimal confirmedAmount,
      RefundReservationStatus status, Instant expireAt, int version, List<RefundReservationTarget> targets) {
    RefundAmountReservation r = new RefundAmountReservation();
    r.id = id; r.tenantId = tenantId; r.reservationNo = reservationNo;
    r.refundRequestId = refundRequestId; r.paymentOrderId = paymentOrderId;
    r.originalPaymentTransactionId = originalPaymentTransactionId; r.customerId = customerId;
    r.currency = currency; r.requestedAmount = scale(requestedAmount);
    r.reservedAmount = scale(reservedAmount); r.confirmedAmount = scale(confirmedAmount);
    r.status = status; r.expireAt = expireAt; r.version = version; r.persistedVersion = version;
    if (targets != null) r.targets.addAll(targets);
    return r;
  }

  public void confirm(BigDecimal amount) {
    if (status != RefundReservationStatus.RESERVED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    if (amount == null || amount.signum() <= 0 || amount.scale() > 2 || amount.compareTo(reservedAmount) > 0) {
      throw new BusinessException(FinanceErrors.REFUND_RESERVATION_INVALID);
    }
    confirmedAmount = scale(amount);
    status = RefundReservationStatus.CONFIRMED;
    version++;
  }

  public void release() {
    if (status != RefundReservationStatus.RESERVED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    status = RefundReservationStatus.RELEASED;
    version++;
  }

  public void expire() {
    if (status != RefundReservationStatus.RESERVED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    status = RefundReservationStatus.EXPIRED;
    version++;
  }

  public void keepReservedOnUnknown() {
    if (status != RefundReservationStatus.RESERVED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
  }

  private static BigDecimal scale(BigDecimal value) {
    return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
  }
}
