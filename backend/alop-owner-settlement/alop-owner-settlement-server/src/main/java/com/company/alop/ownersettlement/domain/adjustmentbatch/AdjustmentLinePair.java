package com.company.alop.ownersettlement.domain.adjustmentbatch;

import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementItem;
import java.util.Objects;

/** Pairs a reversal line (negating a prior item) with its replacement corrected line. */
public record AdjustmentLinePair(OwnerSettlementItem reversalItem, OwnerSettlementItem correctedItem) {

  public AdjustmentLinePair {
    Objects.requireNonNull(reversalItem, "reversalItem must not be null");
    Objects.requireNonNull(correctedItem, "correctedItem must not be null");
  }
}
