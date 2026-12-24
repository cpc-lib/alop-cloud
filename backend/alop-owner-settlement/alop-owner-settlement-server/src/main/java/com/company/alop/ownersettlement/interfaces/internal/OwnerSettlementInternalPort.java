package com.company.alop.ownersettlement.interfaces.internal;

import com.company.alop.ownersettlement.api.dto.OwnerSettlementBatchDto;
import com.company.alop.ownersettlement.api.dto.OwnerStatementDto;
import com.company.alop.ownersettlement.api.enums.OwnerPayableStatus;
import java.util.Optional;

/** Internal mTLS/service-to-service port for AP payable confirmation and cross-service lookups. */
public interface OwnerSettlementInternalPort {

  Optional<OwnerStatementDto> findStatement(long tenantId, long statementId);

  Optional<OwnerSettlementBatchDto> findBatch(long tenantId, long batchId);

  OwnerStatementDto confirmApPayable(
      long tenantId, long statementId, long apPayableId, OwnerPayableStatus payableStatus, String idempotencyKey);
}
