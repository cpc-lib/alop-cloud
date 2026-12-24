package com.company.alop.ap.domain.payable;

import com.company.alop.ap.api.enums.PayableStatus;
import com.company.alop.ap.domain.model.ApDomainException;
import com.company.alop.ap.domain.model.Money;
import com.company.alop.ap.domain.specification.PayablePayoutSpecification;
import java.time.LocalDate;
import java.util.Objects;

/** AP payable aggregate; persistence and outbox concerns remain outside the domain. */
public final class Payable {
  private static final PayablePayoutSpecification PAYOUT_SPECIFICATION =
      new PayablePayoutSpecification();

  private final long id;
  private final long tenantId;
  private final String payableNo;
  private final long supplierId;
  private final String sourceType;
  private final long sourceId;
  private final Money originalAmount;
  private final LocalDate dueDate;
  private Money adjustmentAmount;
  private Money paidAmount;
  private PayableStatus status;
  private int version;

  private Payable(
      long id,
      long tenantId,
      String payableNo,
      long supplierId,
      String sourceType,
      long sourceId,
      Money originalAmount,
      LocalDate dueDate) {
    if (id <= 0 || tenantId <= 0 || supplierId <= 0 || sourceId <= 0
        || payableNo == null || payableNo.isBlank()
        || sourceType == null || sourceType.isBlank()
        || originalAmount == null || !originalAmount.isPositive()
        || dueDate == null) {
      throw new IllegalArgumentException("payable identity, source, amount and due date are required");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.payableNo = payableNo.trim();
    this.supplierId = supplierId;
    this.sourceType = sourceType.trim();
    this.sourceId = sourceId;
    this.originalAmount = originalAmount;
    this.dueDate = dueDate;
    this.adjustmentAmount = new Money(java.math.BigDecimal.ZERO, originalAmount.currency());
    this.paidAmount = new Money(java.math.BigDecimal.ZERO, originalAmount.currency());
    this.status = PayableStatus.OPEN;
  }

  public static Payable open(
      long id,
      long tenantId,
      String payableNo,
      long supplierId,
      String sourceType,
      long sourceId,
      Money originalAmount,
      LocalDate dueDate) {
    return new Payable(id, tenantId, payableNo, supplierId, sourceType, sourceId, originalAmount, dueDate);
  }

  public static Payable restore(
      long id,
      long tenantId,
      String payableNo,
      long supplierId,
      String sourceType,
      long sourceId,
      Money originalAmount,
      Money adjustmentAmount,
      Money paidAmount,
      LocalDate dueDate,
      PayableStatus status,
      int version) {
    Payable payable = new Payable(
        id, tenantId, payableNo, supplierId, sourceType, sourceId, originalAmount, dueDate);
    payable.requireMoney(adjustmentAmount);
    payable.requireMoney(paidAmount);
    Objects.requireNonNull(status, "status must not be null");
    if (version < 0) {
      throw new IllegalArgumentException("version must not be negative");
    }
    payable.adjustmentAmount = adjustmentAmount;
    payable.paidAmount = paidAmount;
    payable.status = status;
    payable.version = version;
    return payable;
  }

  public void adjust(Money delta) {
    requireMoney(delta);
    requireNonTerminal();
    Money nextAdjustment = adjustmentAmount.add(delta);
    Money nextPayable = originalAmount.add(nextAdjustment);
    if (nextPayable.isNegative() || nextPayable.compareTo(paidAmount) < 0) {
      throw new ApDomainException(
          "AP_PAYABLE_OUTSTANDING_NEGATIVE", "adjustment would make outstanding negative");
    }
    adjustmentAmount = nextAdjustment;
    version++;
  }

  public void recordPayout(Money amount) {
    PAYOUT_SPECIFICATION.ensureSatisfiedBy(this, amount);
    Money nextPaid = paidAmount.add(amount);
    boolean fullyPaid = nextPaid.compareTo(payableAmount()) == 0;
    PayableStateMachine.Trigger trigger = fullyPaid
        ? (status == PayableStatus.OVERDUE
            ? PayableStateMachine.Trigger.SETTLE
            : PayableStateMachine.Trigger.PAY)
        : PayableStateMachine.Trigger.PARTIAL_PAY;
    status = PayableStateMachine.transition(status, trigger);
    paidAmount = nextPaid;
    version++;
  }

  public void markOverdue(LocalDate today) {
    Objects.requireNonNull(today, "today must not be null");
    if (today.isAfter(dueDate)
        && (status == PayableStatus.OPEN || status == PayableStatus.PARTIALLY_PAID)) {
      status = PayableStateMachine.transition(status, PayableStateMachine.Trigger.OVERDUE);
      version++;
    }
  }

  public void cancel() {
    status = PayableStateMachine.transition(status, PayableStateMachine.Trigger.CANCEL);
    version++;
  }

  public void writeOff() {
    status = PayableStateMachine.transition(status, PayableStateMachine.Trigger.WRITE_OFF);
    version++;
  }

  public Money payableAmount() {
    return originalAmount.add(adjustmentAmount);
  }

  public Money outstandingAmount() {
    return payableAmount().subtract(paidAmount);
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String payableNo() { return payableNo; }
  public long supplierId() { return supplierId; }
  public String sourceType() { return sourceType; }
  public long sourceId() { return sourceId; }
  public Money originalAmount() { return originalAmount; }
  public Money adjustmentAmount() { return adjustmentAmount; }
  public Money paidAmount() { return paidAmount; }
  public LocalDate dueDate() { return dueDate; }
  public PayableStatus status() { return status; }
  public int version() { return version; }

  private void requireMoney(Money amount) {
    Objects.requireNonNull(amount, "money must not be null");
    if (!originalAmount.currency().equals(amount.currency())) {
      throw new ApDomainException("AP_CURRENCY_MISMATCH", "money currency must match payable currency");
    }
  }

  private void requireNonTerminal() {
    if (status == PayableStatus.PAID
        || status == PayableStatus.CANCELLED
        || status == PayableStatus.WRITTEN_OFF) {
      throw new ApDomainException("AP_PAYABLE_TERMINAL", "terminal payable cannot change");
    }
  }
}
