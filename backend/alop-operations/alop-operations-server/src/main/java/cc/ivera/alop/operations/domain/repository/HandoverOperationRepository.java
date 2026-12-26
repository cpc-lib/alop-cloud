package cc.ivera.alop.operations.domain.repository;

import cc.ivera.alop.operations.domain.handoveroperation.HandoverOperation;
import java.util.Optional;

public interface HandoverOperationRepository {

  Optional<HandoverOperation> findHandover(long tenantId, long handoverId);

  void save(HandoverOperation handover);
}
