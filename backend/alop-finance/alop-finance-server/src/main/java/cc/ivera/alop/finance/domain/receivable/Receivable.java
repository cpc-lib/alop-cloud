package cc.ivera.alop.finance.domain.receivable;

import cc.ivera.alop.finance.api.enums.ChargeType;
import cc.ivera.alop.finance.api.enums.ReceivableStatus;
import cc.ivera.alop.finance.domain.model.FinanceErrors;
import cc.ivera.alop.framework.common.error.BusinessException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;

/** Receivable aggregate root: receivableAmount=original+adjustment; outstanding=receivable-allocated. */
public class Receivable {

  public long id;
  public long tenantId;
  public String receivableNo;
  public long customerId;
  public long agreementId;
  public long billId;
  public String chargeType;
  public LocalDate dueDate;
  public BigDecimal originalAmount;
  public BigDecimal adjustmentAmount;
  public BigDecimal receivableAmount;
  public BigDecimal allocatedAmount;
  public BigDecimal outstandingAmount;
  public ReceivableStatus status;
  public int version;
  public transient int persistedVersion;
  public Instant createdAt;
  public Instant updatedAt;

  public static Receivable create(
      long id, long tenantId, String receivableNo, long customerId, long agreementId, long billId,
      String chargeType, LocalDate dueDate, BigDecimal amount, Instant now) {
    if (id <= 0 || tenantId <= 0 || customerId <= 0 || agreementId <= 0 || billId <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    if (receivableNo == null || receivableNo.isBlank() || dueDate == null) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    ChargeType.valueOf(requireChargeType(chargeType));
    BigDecimal normalized = normalizePositive(amount);
    Receivable r = new Receivable();
    r.id = id;
    r.tenantId = tenantId;
    r.receivableNo = receivableNo.trim();
    r.customerId = customerId;
    r.agreementId = agreementId;
    r.billId = billId;
    r.chargeType = chargeType.trim().toUpperCase();
    r.dueDate = dueDate;
    r.originalAmount = normalized;
    r.adjustmentAmount = scale(BigDecimal.ZERO);
    r.receivableAmount = normalized;
    r.allocatedAmount = scale(BigDecimal.ZERO);
    r.outstandingAmount = normalized;
    r.status = ReceivableStatus.OPEN;
    r.version = 0;
    r.persistedVersion = 0;
    r.createdAt = now;
    r.updatedAt = now;
    return r;
  }

  public static Receivable rehydrate(
      long id, long tenantId, String receivableNo, long customerId, long agreementId, long billId,
      String chargeType, LocalDate dueDate, BigDecimal originalAmount, BigDecimal adjustmentAmount,
      BigDecimal receivableAmount, BigDecimal allocatedAmount, BigDecimal outstandingAmount,
      ReceivableStatus status, int version, Instant createdAt, Instant updatedAt) {
    Receivable r = new Receivable();
    r.id = id; r.tenantId = tenantId; r.receivableNo = receivableNo;
    r.customerId = customerId; r.agreementId = agreementId; r.billId = billId;
    r.chargeType = chargeType; r.dueDate = dueDate;
    r.originalAmount = scale(originalAmount); r.adjustmentAmount = scale(adjustmentAmount);
    r.receivableAmount = scale(receivableAmount); r.allocatedAmount = scale(allocatedAmount);
    r.outstandingAmount = scale(outstandingAmount); r.status = status; r.version = version;
    r.persistedVersion = version;
    r.createdAt = createdAt; r.updatedAt = updatedAt;
    return r;
  }

  public void allocate(BigDecimal amount, Instant now) {
    if (status == ReceivableStatus.WRITTEN_OFF || status == ReceivableStatus.SETTLED) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    BigDecimal value = normalizePositive(amount);
    if (value.compareTo(outstandingAmount) > 0) {
      throw new BusinessException(FinanceErrors.ALLOCATION_EXCEEDS);
    }
    allocatedAmount = scale(allocatedAmount.add(value));
    outstandingAmount = scale(outstandingAmount.subtract(value));
    status = outstandingAmount.signum() == 0 ? ReceivableStatus.SETTLED : ReceivableStatus.PARTIALLY_SETTLED;
    version++;
    updatedAt = now;
  }

  public void reverseAllocation(BigDecimal amount, Instant now) {
    BigDecimal value = normalizePositive(amount);
    if (value.compareTo(allocatedAmount) > 0) {
      throw new BusinessException(FinanceErrors.ALLOCATION_EXCEEDS);
    }
    allocatedAmount = scale(allocatedAmount.subtract(value));
    outstandingAmount = scale(outstandingAmount.add(value));
    if (status != ReceivableStatus.WRITTEN_OFF) {
      status = allocatedAmount.signum() == 0 ? ReceivableStatus.OPEN : ReceivableStatus.PARTIALLY_SETTLED;
    }
    version++;
    updatedAt = now;
  }

  public void applyAdjustment(BigDecimal delta, Instant now) {
    if (status == ReceivableStatus.WRITTEN_OFF) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    BigDecimal value = scale(delta);
    BigDecimal nextAdjustment = adjustmentAmount.add(value);
    BigDecimal nextReceivable = originalAmount.add(nextAdjustment);
    if (nextReceivable.signum() < 0 || nextReceivable.compareTo(allocatedAmount) < 0) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
    adjustmentAmount = nextAdjustment;
    receivableAmount = nextReceivable;
    outstandingAmount = scale(receivableAmount.subtract(allocatedAmount));
    if (status != ReceivableStatus.OVERDUE) {
      status = outstandingAmount.signum() == 0 ? ReceivableStatus.SETTLED : ReceivableStatus.OPEN;
    }
    version++;
    updatedAt = now;
  }

  public boolean markOverdue(LocalDate today, Instant now) {
    if (status != ReceivableStatus.OPEN && status != ReceivableStatus.PARTIALLY_SETTLED) {
      return false;
    }
    if (outstandingAmount.signum() <= 0 || !dueDate.isBefore(today)) {
      return false;
    }
    status = ReceivableStatus.OVERDUE;
    version++;
    updatedAt = now;
    return true;
  }

  public void writeOff(Instant now) {
    if (status != ReceivableStatus.OPEN && status != ReceivableStatus.OVERDUE) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    if (outstandingAmount.signum() <= 0) {
      throw new BusinessException(FinanceErrors.INVALID_STATE_TRANSITION);
    }
    allocatedAmount = scale(allocatedAmount.add(outstandingAmount));
    outstandingAmount = scale(BigDecimal.ZERO);
    status = ReceivableStatus.WRITTEN_OFF;
    version++;
    updatedAt = now;
  }

  public void assertInvariants() {
    if (receivableAmount.compareTo(originalAmount.add(adjustmentAmount)) != 0
        || outstandingAmount.compareTo(receivableAmount.subtract(allocatedAmount)) != 0
        || outstandingAmount.signum() < 0) {
      throw new BusinessException(FinanceErrors.INVALID_MONEY);
    }
  }

  private static String requireChargeType(String value) {
    if (value == null || value.isBlank()) {
      throw new BusinessException(FinanceErrors.INVALID_ARGUMENT);
    }
    return value.trim().toUpperCase();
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
