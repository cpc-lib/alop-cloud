package cc.ivera.alop.finance.domain.securitydeposit;

import cc.ivera.alop.finance.api.enums.SecurityDepositStatus;
import cc.ivera.alop.finance.domain.model.FinanceErrors;
import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.math.RoundingMode;

/** Security deposit liability account; availableBalance = received - deducted - refunded - reservedRefund. */
public class SecurityDepositAccount {

  public long id;
  public long tenantId;
  public long agreementId;
  public long customerId;
  public String currency;
  public BigDecimal requiredAmount;
  public BigDecimal receivedAmount;
  public BigDecimal deductedAmount;
  public BigDecimal refundedAmount;
  public BigDecimal reservedRefundAmount;
  public BigDecimal availableBalance;
  public SecurityDepositStatus status;
  public int version;
  public transient int persistedVersion;

  public static SecurityDepositAccount create(
      long id, long tenantId, long agreementId, long customerId, String currency, BigDecimal requiredAmount) {
    if (id <= 0 || tenantId <= 0 || agreementId <= 0 || customerId <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (requiredAmount == null || requiredAmount.signum() <= 0 || requiredAmount.scale() > 2) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    SecurityDepositAccount a = new SecurityDepositAccount();
    a.id = id; a.tenantId = tenantId; a.agreementId = agreementId; a.customerId = customerId;
    a.currency = currency == null ? "CNY" : currency.trim().toUpperCase();
    a.requiredAmount = scale(requiredAmount);
    a.receivedAmount = scale(BigDecimal.ZERO);
    a.deductedAmount = scale(BigDecimal.ZERO);
    a.refundedAmount = scale(BigDecimal.ZERO);
    a.reservedRefundAmount = scale(BigDecimal.ZERO);
    a.availableBalance = scale(BigDecimal.ZERO);
    a.status = SecurityDepositStatus.REQUIRED;
    a.version = 0;
    a.persistedVersion = 0;
    return a;
  }

  public static SecurityDepositAccount rehydrate(
      long id, long tenantId, long agreementId, long customerId, String currency,
      BigDecimal requiredAmount, BigDecimal receivedAmount, BigDecimal deductedAmount,
      BigDecimal refundedAmount, BigDecimal reservedRefundAmount, BigDecimal availableBalance,
      SecurityDepositStatus status, int version) {
    SecurityDepositAccount a = new SecurityDepositAccount();
    a.id = id; a.tenantId = tenantId; a.agreementId = agreementId; a.customerId = customerId;
    a.currency = currency; a.requiredAmount = scale(requiredAmount);
    a.receivedAmount = scale(receivedAmount); a.deductedAmount = scale(deductedAmount);
    a.refundedAmount = scale(refundedAmount); a.reservedRefundAmount = scale(reservedRefundAmount);
    a.availableBalance = scale(availableBalance); a.status = status; a.version = version;
    a.persistedVersion = version;
    return a;
  }

  public void receive(BigDecimal amount) {
    if (status != SecurityDepositStatus.REQUIRED && status != SecurityDepositStatus.PARTIALLY_PAID) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    BigDecimal v = normalizePositive(amount);
    if (receivedAmount.add(v).compareTo(requiredAmount) > 0) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    receivedAmount = scale(receivedAmount.add(v));
    availableBalance = scale(availableBalance.add(v));
    status = receivedAmount.compareTo(requiredAmount) == 0
        ? SecurityDepositStatus.PAID : SecurityDepositStatus.PARTIALLY_PAID;
    version++;
  }

  public void deduct(BigDecimal amount) {
    if (status != SecurityDepositStatus.PAID && status != SecurityDepositStatus.PARTIALLY_DEDUCTED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    BigDecimal v = normalizePositive(amount);
    if (v.compareTo(availableBalance) > 0) {
      throw new BusinessException(FinanceErrors.DEPOSIT_BALANCE_INSUFFICIENT);
    }
    deductedAmount = scale(deductedAmount.add(v));
    availableBalance = scale(availableBalance.subtract(v));
    status = SecurityDepositStatus.PARTIALLY_DEDUCTED;
    version++;
  }

  public void startRefund(BigDecimal amount) {
    if (status != SecurityDepositStatus.PAID && status != SecurityDepositStatus.PARTIALLY_DEDUCTED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    BigDecimal v = normalizePositive(amount);
    if (v.compareTo(availableBalance) > 0) {
      throw new BusinessException(FinanceErrors.DEPOSIT_BALANCE_INSUFFICIENT);
    }
    reservedRefundAmount = scale(reservedRefundAmount.add(v));
    status = SecurityDepositStatus.REFUNDING;
    version++;
  }

  public void completeRefund(BigDecimal amount) {
    if (status != SecurityDepositStatus.REFUNDING) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    BigDecimal v = normalizePositive(amount);
    if (v.compareTo(reservedRefundAmount) > 0 || v.compareTo(availableBalance) > 0) {
      throw new BusinessException(FinanceErrors.DEPOSIT_BALANCE_INSUFFICIENT);
    }
    reservedRefundAmount = scale(reservedRefundAmount.subtract(v));
    refundedAmount = scale(refundedAmount.add(v));
    availableBalance = scale(availableBalance.subtract(v));
    if (reservedRefundAmount.signum() == 0) {
      status = SecurityDepositStatus.REFUNDED;
    }
    version++;
  }

  public void closeZeroBalance() {
    if (availableBalance.signum() != 0 || reservedRefundAmount.signum() != 0
        || (status != SecurityDepositStatus.PARTIALLY_DEDUCTED && status != SecurityDepositStatus.REFUNDED)) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    status = SecurityDepositStatus.CLOSED;
    version++;
  }

  public void assertInvariant() {
    BigDecimal computed = receivedAmount.subtract(deductedAmount).subtract(refundedAmount).subtract(reservedRefundAmount);
    if (availableBalance.signum() < 0 || computed.compareTo(availableBalance) != 0) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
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
