package com.company.alop.finance.domain.repository;

import com.company.alop.finance.domain.reconciliation.ReconciliationBatch;
import java.util.Optional;

public interface ReconciliationRepository {

  Optional<ReconciliationBatch> findBatch(long tenantId, long batchId);

  void save(ReconciliationBatch batch);
}
