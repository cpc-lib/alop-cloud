package com.company.alop.ownersettlement.domain.adjustmentbatch;

import com.company.alop.ownersettlement.domain.model.OwnerSettlementDomainException;
import com.company.alop.ownersettlement.domain.model.OwnerSettlementErrors;
import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementBatch;
import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementItem;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.function.LongSupplier;

/**
 * Factory creating post-close adjustment batches without mutating the original batch (INV-OS-4).
 * Reversal items negate prior lines; corrected items carry the new calculation.
 */
public final class AdjustmentBatchFactory {

  public OwnerSettlementBatch createAdjustmentBatch(
      long newBatchId,
      String newBatchNo,
      OwnerSettlementBatch originalBatch,
      List<OwnerSettlementItem> correctedItems,
      String reason,
      LongSupplier itemIdGenerator,
      Instant now) {
    Objects.requireNonNull(originalBatch, "originalBatch must not be null");
    Objects.requireNonNull(correctedItems, "correctedItems must not be null");
    Objects.requireNonNull(itemIdGenerator, "itemIdGenerator must not be null");
    Objects.requireNonNull(now, "now must not be null");

    if (!originalBatch.isImmutable()) {
      throw new OwnerSettlementDomainException(
          OwnerSettlementErrors.OS_INVALID_STATE_TRANSITION,
          false,
          "Adjustment batch requires an immutable original batch, found status=" + originalBatch.status());
    }

    OwnerSettlementBatch adjustment = OwnerSettlementBatch.createAdjustmentDraft(
        newBatchId,
        originalBatch.tenantId(),
        newBatchNo,
        originalBatch.ownerId(),
        originalBatch.id(),
        originalBatch.periodStart(),
        originalBatch.periodEnd(),
        originalBatch.currency(),
        now);

    List<OwnerSettlementItem> allLines = new ArrayList<>();
    for (OwnerSettlementItem prior : originalBatch.items()) {
      allLines.add(prior.reversal(itemIdGenerator.getAsLong(), newBatchId, reason));
    }
    for (OwnerSettlementItem corrected : correctedItems) {
      allLines.add(new OwnerSettlementItem(
          itemIdGenerator.getAsLong(),
          originalBatch.tenantId(),
          newBatchId,
          corrected.source(),
          corrected.category(),
          corrected.grossAmount(),
          corrected.deductionAmount(),
          corrected.settlementAmount(),
          corrected.calculationTraceJson()));
    }

    adjustment.applyCalculatedItems(allLines, now);
    return adjustment;
  }
}
