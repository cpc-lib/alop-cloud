package cc.ivera.alop.ownersettlement.application.command;

import cc.ivera.alop.ownersettlement.domain.settlementbatch.OwnerSettlementItem;
import java.util.List;

public record CreateAdjustmentBatchCommand(
    long tenantId,
    long originalBatchId,
    String newBatchNo,
    String reason,
    List<OwnerSettlementItem> correctedItems,
    String correctionRequestId) {}
