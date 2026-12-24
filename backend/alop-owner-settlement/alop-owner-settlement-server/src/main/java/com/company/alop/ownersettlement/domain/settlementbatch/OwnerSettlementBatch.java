package com.company.alop.ownersettlement.domain.settlementbatch;

import com.company.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import com.company.alop.ownersettlement.api.enums.SettlementBatchType;
import com.company.alop.ownersettlement.domain.model.DateRange;
import com.company.alop.ownersettlement.domain.model.MoneyAmount;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementErrors;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;

/**
 * Aggregate root representing a calculation batch for an owner over {@code [periodStart, periodEnd)}.
 *
 * <p>Enforces:
 * <ul>
 *   <li>INV-OS-1: no duplicate {@code (sourceType, sourceId)} within the batch</li>
 *   <li>INV-OS-4: closed / CALCULATED batches are immutable</li>
 *   <li>INV-OS-5: {@code payableAmount = grossEligibleAmount - deductionAmount >= 0}</li>
 * </ul>
 */
public final class OwnerSettlementBatch {

  private final long id;
  private final long tenantId;
  private final String batchNo;
  private final long ownerId;
  private final SettlementBatchType batchType;
  private final Long originalBatchId;
  private final DateRange period;
  private MoneyAmount grossEligibleAmount;
  private MoneyAmount deductionAmount;
  private MoneyAmount payableAmount;
  private final String currency;
  private OwnerSettlementStatus status;
  private int version;
  private final Instant createdAt;
  private Instant updatedAt;
  private final List<OwnerSettlementItem> items = new ArrayList<>();

  public OwnerSettlementBatch(
      long id,
      long tenantId,
      String batchNo,
      long ownerId,
      SettlementBatchType batchType,
      Long originalBatchId,
      LocalDate periodStart,
      LocalDate periodEnd,
      MoneyAmount grossEligibleAmount,
      MoneyAmount deductionAmount,
      MoneyAmount payableAmount,
      String currency,
      OwnerSettlementStatus status,
      int version,
      Instant createdAt,
      Instant updatedAt,
      List<OwnerSettlementItem> initialItems) {
    if (tenantId <= 0 || ownerId <= 0) {
      throw new IllegalArgumentException("tenantId and ownerId must be positive");
    }
    if (batchNo == null || batchNo.isBlank()) {
      throw new IllegalArgumentException("batchNo must not be blank");
    }
    if (currency == null || currency.isBlank()) {
      throw new IllegalArgumentException("currency must not be blank");
    }
    this.id = id;
    this.tenantId = tenantId;
    this.batchNo = batchNo.trim();
    this.ownerId = ownerId;
    this.batchType = Objects.requireNonNull(batchType, "batchType must not be null");
    this.originalBatchId = originalBatchId;
    this.period = new DateRange(periodStart, periodEnd);
    this.grossEligibleAmount = Objects.requireNonNull(grossEligibleAmount, "grossEligibleAmount must not be null");
    this.deductionAmount = Objects.requireNonNull(deductionAmount, "deductionAmount must not be null");
    this.payableAmount = Objects.requireNonNull(payableAmount, "payableAmount must not be null");
    this.currency = currency.trim().toUpperCase();
    this.status = Objects.requireNonNull(status, "status must not be null");
    this.version = version;
    this.createdAt = Objects.requireNonNull(createdAt, "createdAt must not be null");
    this.updatedAt = Objects.requireNonNull(updatedAt, "updatedAt must not be null");
    if (initialItems != null) {
      this.items.addAll(initialItems);
    }
  }

  public static OwnerSettlementBatch createDraft(
      long id,
      long tenantId,
      String batchNo,
      long ownerId,
      LocalDate periodStart,
      LocalDate periodEnd,
      String currency,
      Instant now) {
    return new OwnerSettlementBatch(
        id, tenantId, batchNo, ownerId, SettlementBatchType.REGULAR, null,
        periodStart, periodEnd, MoneyAmount.ZERO, MoneyAmount.ZERO, MoneyAmount.ZERO,
        currency, OwnerSettlementStatus.DRAFT, 0, now, now, List.of());
  }

  public static OwnerSettlementBatch createAdjustmentDraft(
      long id,
      long tenantId,
      String batchNo,
      long ownerId,
      long originalBatchId,
      LocalDate periodStart,
      LocalDate periodEnd,
      String currency,
      Instant now) {
    return new OwnerSettlementBatch(
        id, tenantId, batchNo, ownerId, SettlementBatchType.ADJUSTMENT, originalBatchId,
        periodStart, periodEnd, MoneyAmount.ZERO, MoneyAmount.ZERO, MoneyAmount.ZERO,
        currency, OwnerSettlementStatus.DRAFT, 0, now, now, List.of());
  }

  public void assertMutable() {
    if (status.isImmutableBatchState()) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_BATCH_IMMUTABLE,
          false,
          "Batch " + batchNo + " in status " + status + " is immutable; use an adjustment batch");
    }
  }

  public void applyCalculatedItems(List<OwnerSettlementItem> calculatedItems, Instant now) {
    assertMutable();
    Objects.requireNonNull(calculatedItems, "calculatedItems must not be null");
    Set<String> seenSources = new HashSet<>();
    MoneyAmount totalGross = MoneyAmount.ZERO;
    MoneyAmount totalDeduction = MoneyAmount.ZERO;
    for (OwnerSettlementItem item : calculatedItems) {
      if (item.tenantId() != this.tenantId) {
        throw new OwnerSettlementDomainException(
            OwnerSettlementErrors.OS_TENANT_ISOLATION_VIOLATION, false, "Item tenantId mismatch");
      }
      if (!seenSources.add(item.source().canonicalKey())) {
        throw new OwnerSettlementDomainException(
            OwnerSettlementErrors.OS_SOURCE_ALREADY_CONSUMED,
            false,
            "Duplicate source in batch: " + item.source().canonicalKey());
      }
      totalGross = totalGross.add(item.grossAmount());
      totalDeduction = totalDeduction.add(item.deductionAmount());
    }
    MoneyAmount payable = totalGross.subtract(totalDeduction);
    if (this.batchType == SettlementBatchType.REGULAR && payable.isNegative()) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_PAYABLE_NEGATIVE,
          false,
          "Payable amount cannot be negative: " + payable);
    }
    this.items.clear();
    this.items.addAll(calculatedItems);
    this.grossEligibleAmount = totalGross;
    this.deductionAmount = totalDeduction;
    this.payableAmount = payable;
    transitionTo(OwnerSettlementStatus.CALCULATED, now);
  }

  public void transitionTo(OwnerSettlementStatus target, Instant now) {
    if (!this.status.canTransitionTo(target)) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_INVALID_STATE_TRANSITION,
          false,
          "Invalid batch transition: " + this.status + " -> " + target);
    }
    this.status = target;
    this.version++;
    this.updatedAt = Objects.requireNonNull(now, "now must not be null");
  }

  public boolean isImmutable() {
    return status.isImmutableBatchState();
  }

  public long id() { return id; }
  public long tenantId() { return tenantId; }
  public String batchNo() { return batchNo; }
  public long ownerId() { return ownerId; }
  public SettlementBatchType batchType() { return batchType; }
  public Long originalBatchId() { return originalBatchId; }
  public DateRange period() { return period; }
  public LocalDate periodStart() { return period.start(); }
  public LocalDate periodEnd() { return period.end(); }
  public MoneyAmount grossEligibleAmount() { return grossEligibleAmount; }
  public MoneyAmount deductionAmount() { return deductionAmount; }
  public MoneyAmount payableAmount() { return payableAmount; }
  public String currency() { return currency; }
  public OwnerSettlementStatus status() { return status; }
  public int version() { return version; }
  public Instant createdAt() { return createdAt; }
  public Instant updatedAt() { return updatedAt; }
  public List<OwnerSettlementItem> items() { return Collections.unmodifiableList(items); }
}
