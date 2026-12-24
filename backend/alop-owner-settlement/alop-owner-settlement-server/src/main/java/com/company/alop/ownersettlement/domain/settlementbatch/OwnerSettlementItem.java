package com.company.alop.ownersettlement.domain.settlementbatch;

import com.company.alop.ownersettlement.api.enums.SettlementLineCategory;
import com.company.alop.ownersettlement.api.enums.SettlementSourceType;
import com.company.alop.ownersettlement.domain.model.MoneyAmount;
import com.company.alop.ownersettlement.domain.model.SourceReference;
import java.util.Objects;

/**
 * One calculated line referencing exactly one source business record (INV-OS-9).
 * Stores {@code calculationTraceJson} with snapshotted rule version for reproducibility (INV-OS-2).
 */
public record OwnerSettlementItem(
    long id,
    long tenantId,
    long batchId,
    SourceReference source,
    SettlementLineCategory category,
    MoneyAmount grossAmount,
    MoneyAmount deductionAmount,
    MoneyAmount settlementAmount,
    String calculationTraceJson) {

  public OwnerSettlementItem {
    if (tenantId <= 0 || batchId <= 0) {
      throw new IllegalArgumentException("tenantId and batchId must be positive");
    }
    Objects.requireNonNull(source, "source must not be null");
    Objects.requireNonNull(category, "category must not be null");
    Objects.requireNonNull(grossAmount, "grossAmount must not be null");
    Objects.requireNonNull(deductionAmount, "deductionAmount must not be null");
    Objects.requireNonNull(settlementAmount, "settlementAmount must not be null");
    calculationTraceJson = (calculationTraceJson == null || calculationTraceJson.isBlank())
        ? "{}" : calculationTraceJson;
  }

  public OwnerSettlementItem reversal(long newId, long adjustmentBatchId, String reason) {
    String trace = "{\"reversalOfItemId\":" + id
        + ",\"originalBatchId\":" + batchId
        + ",\"originalSource\":\"" + source.canonicalKey()
        + "\",\"reason\":\"" + (reason == null ? "" : reason.replace("\"", "'")) + "\"}";
    return new OwnerSettlementItem(
        newId,
        tenantId,
        adjustmentBatchId,
        SourceReference.of(SettlementSourceType.REVERSAL, id + ":" + source.canonicalKey()),
        category,
        grossAmount.negate(),
        deductionAmount.negate(),
        settlementAmount.negate(),
        trace);
  }
}
