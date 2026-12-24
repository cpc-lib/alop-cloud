package com.company.alop.ownersettlement.application.command;

import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementItem;
import java.util.List;

public record CreateAdjustmentBatchCommand(
    long tenantId,
    long originalBatchId,
    String newBatchNo,
    String reason,
    List<OwnerSettlementItem> correctedItems,
    String correctionRequestId) {}
