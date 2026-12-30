package cc.ivera.alop.ownersettlement.domain.statement;

import cc.ivera.alop.ownersettlement.api.enums.OwnerPayableStatus;
import cc.ivera.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import cc.ivera.alop.ownersettlement.domain.model.DateRange;
import cc.ivera.alop.ownersettlement.domain.model.MoneyAmount;
import cc.ivera.alop.ownersettlement.domain.model.OwnerPayableLink;
import cc.ivera.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import cc.ivera.alop.ownersettlement.domain.model.OwnerSettlementErrors;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;

/**
 * Aggregate root representing the reviewable statement aggregating one or more batches.
 * Approval is the strict gate before {@code OwnerPayable} creation in AP (INV-OS-3, INV-OS-7).
 */
public final class OwnerStatement {

  private final long id;
  private final long tenantId;
  private final String statementNo;
  private final long ownerId;
  private final DateRange period;
  private final MoneyAmount totalGrossAmount;
  private final MoneyAmount totalDeductionAmount;
  private final MoneyAmount totalPayableAmount;
  private final String currency;
  private final List<Long> batchIds;
  private OwnerSettlementStatus status;
  private OwnerPayableLink payableLink;
  private String decisionReason;
  private int version;
  private final Instant createdAt;
  private Instant updatedAt;

  public OwnerStatement(
      long id,
      long tenantId,
      String statementNo,
      long ownerId,
      LocalDate periodStart,
      LocalDate periodEnd,
      MoneyAmount totalGrossAmount,
      MoneyAmount totalDeductionAmount,
      MoneyAmount totalPayableAmount,
      String currency,
      List<Long> batchIds,
      OwnerSettlementStatus status,
      OwnerPayableLink payableLink,
      String decisionReason,
      int version,
      Instant createdAt,
      Instant updatedAt) {
    if (tenantId <= 0 || ownerId <= 0) {
      throw new IllegalArgumentException("tenantId and ownerId must be positive");
    }
    if (batchIds == null || batchIds.isEmpty()) {
      throw new IllegalArgumentException("batchIds must not be empty");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.statementNo = Objects.requireNonNull(statementNo, "statementNo must not be null").trim();
    this.ownerId = ownerId;
    this.period = new DateRange(periodStart, periodEnd);
    this.totalGrossAmount = Objects.requireNonNull(totalGrossAmount, "totalGrossAmount must not be null");
    this.totalDeductionAmount = Objects.requireNonNull(totalDeductionAmount, "totalDeductionAmount must not be null");
    this.totalPayableAmount = Objects.requireNonNull(totalPayableAmount, "totalPayableAmount must not be null");
    this.currency = Objects.requireNonNull(currency, "currency must not be null").trim().toUpperCase();
    this.batchIds = List.copyOf(batchIds);
    this.status = Objects.requireNonNull(status, "status must not be null");
    this.payableLink = payableLink;
    this.decisionReason = decisionReason;
    this.version = version;
    this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
  }

  public void submitForReview(Instant now) {
    transition(OwnerSettlementStatus.REVIEWING, now);
  }

  public void approve(int expectedVersion, String reason, Instant now) {
    assertVersion(expectedVersion);
    if (this.status != OwnerSettlementStatus.REVIEWING) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_STATEMENT_NOT_APPROVABLE,
          false,
          "Statement must be REVIEWING to approve, current status=" + this.status);
    }
    if (this.totalPayableAmount.isNegative()) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_PAYABLE_NEGATIVE,
          false,
          "Cannot approve statement with negative payable amount: " + this.totalPayableAmount);
    }
    this.decisionReason = reason;
    this.payableLink = OwnerPayableLink.pendingFor(this.id);
    transition(OwnerSettlementStatus.APPROVED, now);
  }

  public void reject(int expectedVersion, String reason, Instant now) {
    assertVersion(expectedVersion);
    if (this.status != OwnerSettlementStatus.REVIEWING) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_STATEMENT_NOT_APPROVABLE,
          false,
          "Statement must be REVIEWING to reject, current status=" + this.status);
    }
    this.decisionReason = reason;
    transition(OwnerSettlementStatus.REJECTED, now);
  }

  public void reopenToDraft(Instant now) {
    transition(OwnerSettlementStatus.DRAFT, now);
  }

  /** Allowed only after APPROVED and before AP payable creation (STATE-MACHINE.md). */
  public void cancel(int expectedVersion, String reason, Instant now) {
    assertVersion(expectedVersion);
    if (this.status != OwnerSettlementStatus.APPROVED) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_CANCELLATION_NOT_ALLOWED,
          false,
          "Only APPROVED statements prior to payable creation can be cancelled, current=" + this.status);
    }
    if (this.payableLink != null && this.payableLink.apPayableId() != null) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_CANCELLATION_NOT_ALLOWED,
          false,
          "Cannot cancel statement after AP OwnerPayable has been created: " + this.payableLink.apPayableId());
    }
    this.decisionReason = reason;
    transition(OwnerSettlementStatus.CANCELLED, now);
  }

  public void confirmApPayable(long apPayableId, OwnerPayableStatus apStatus, Instant confirmedAt) {
    if (this.status != OwnerSettlementStatus.APPROVED
        && this.status != OwnerSettlementStatus.PAYABLE_CREATED
        && this.status != OwnerSettlementStatus.PAYING
        && this.status != OwnerSettlementStatus.UNKNOWN) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_INVALID_STATE_TRANSITION,
          false,
          "Cannot confirm AP payable in statement status " + this.status);
    }
    this.payableLink = (this.payableLink == null ? OwnerPayableLink.pendingFor(this.id) : this.payableLink)
        .confirm(apPayableId, apStatus, confirmedAt);
    OwnerSettlementStatus next = switch (apStatus) {
      case CREATED -> OwnerSettlementStatus.PAYABLE_CREATED;
      case PAYING -> OwnerSettlementStatus.PAYING;
      case PAID -> OwnerSettlementStatus.PAID;
      case FAILED -> OwnerSettlementStatus.FAILED;
      case UNKNOWN -> OwnerSettlementStatus.UNKNOWN;
      default -> this.status;
    };
    if (next != this.status) {
      transition(next, confirmedAt);
    } else {
      this.updatedAt = confirmedAt;
    }
  }

  public void close(Instant now) {
    transition(OwnerSettlementStatus.CLOSED, now);
  }

  private void assertVersion(int expectedVersion) {
    if (this.version != expectedVersion) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_OPTIMISTIC_LOCK_CONFLICT,
          true,
          "Expected version " + expectedVersion + " but found " + this.version);
    }
  }

  private void transition(OwnerSettlementStatus target, Instant now) {
    if (!this.status.canTransitionTo(target)) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_INVALID_STATE_TRANSITION,
          false,
          "Invalid statement transition: " + this.status + " -> " + target);
    }
    this.status = target;
    this.version++;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String statementNo() { return statementNo; }
  public long ownerId() { return ownerId; }
  public DateRange period() { return period; }
  public LocalDate periodStart() { return period.start(); }
  public LocalDate periodEnd() { return period.end(); }
  public MoneyAmount totalGrossAmount() { return totalGrossAmount; }
  public MoneyAmount totalDeductionAmount() { return totalDeductionAmount; }
  public MoneyAmount totalPayableAmount() { return totalPayableAmount; }
  public String currency() { return currency; }
  public List<Long> batchIds() { return batchIds; }
  public OwnerSettlementStatus status() { return status; }
  public OwnerPayableLink payableLink() { return payableLink; }
  public String decisionReason() { return decisionReason; }
  public int version() { return version; }
  public void recordVersionIncrement() { this.version++; }
  public Instant createdAt() { return createdAt; }
  public Instant updatedAt() { return updatedAt; }
}
