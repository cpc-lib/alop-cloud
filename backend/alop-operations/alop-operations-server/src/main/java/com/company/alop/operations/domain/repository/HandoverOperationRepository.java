package com.company.alop.operations.domain.repository;

import com.company.alop.operations.domain.handoveroperation.HandoverOperation;
import java.util.Optional;

public interface HandoverOperationRepository {

  Optional<HandoverOperation> findHandover(long tenantId, long handoverId);

  void save(HandoverOperation handover);
}
