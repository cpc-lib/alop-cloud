package com.company.alop.ownersettlement.domain.repository;

import com.company.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementBatch;
import java.util.List;
import java.util.Optional;

public interface OwnerSettlementBatchRepository {
  OwnerSettlementBatch save(OwnerSettlementBatch batch);
  Optional<OwnerSettlementBatch> findById(long tenantId, long batchId);
  Optional<OwnerSettlementBatch> findByBatchNo(long tenantId, String batchNo);
  List<OwnerSettlementBatch> findByTenant(long tenantId, Long ownerId, OwnerSettlementStatus status);
}
