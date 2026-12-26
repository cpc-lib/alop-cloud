package cc.ivera.alop.ownersettlement.domain.repository;

import cc.ivera.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import cc.ivera.alop.ownersettlement.domain.settlementbatch.OwnerSettlementBatch;
import java.util.List;
import java.util.Optional;

public interface OwnerSettlementBatchRepository {
  OwnerSettlementBatch save(OwnerSettlementBatch batch);
  Optional<OwnerSettlementBatch> findById(long tenantId, long batchId);
  Optional<OwnerSettlementBatch> findByBatchNo(long tenantId, String batchNo);
  List<OwnerSettlementBatch> findByTenant(long tenantId, Long ownerId, OwnerSettlementStatus status);
}
