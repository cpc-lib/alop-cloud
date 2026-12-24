package com.company.alop.ownersettlement.infrastructure.persistence.repository;

import com.company.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import com.company.alop.ownersettlement.domain.repository.OwnerSettlementBatchRepository;
import com.company.alop.ownersettlement.domain.settlementbatch.OwnerSettlementBatch;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class InMemoryOwnerSettlementBatchRepository implements OwnerSettlementBatchRepository {

  private final Map<String, OwnerSettlementBatch> store = new ConcurrentHashMap<>();

  @Override
  public OwnerSettlementBatch save(OwnerSettlementBatch batch) {
    store.put(batch.tenantId() + ":" + batch.id(), batch);
    return batch;
  }

  @Override
  public Optional<OwnerSettlementBatch> findById(long tenantId, long batchId) {
    return Optional.ofNullable(store.get(tenantId + ":" + batchId));
  }

  @Override
  public Optional<OwnerSettlementBatch> findByBatchNo(long tenantId, String batchNo) {
    return store.values().stream()
        .filter(b -> b.tenantId() == tenantId && b.batchNo().equals(batchNo))
        .findFirst();
  }

  @Override
  public List<OwnerSettlementBatch> findByTenant(long tenantId, Long ownerId, OwnerSettlementStatus status) {
    return store.values().stream()
        .filter(b -> b.tenantId() == tenantId)
        .filter(b -> ownerId == null || b.ownerId() == ownerId)
        .filter(b -> status == null || b.status() == status)
        .toList();
  }
}
