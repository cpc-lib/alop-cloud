package cc.ivera.alop.agreement.domain.repository;

import cc.ivera.alop.agreement.domain.saga.ResourceTransferSaga;
import java.util.Optional;

public interface ResourceTransferSagaRepository {

  void create(ResourceTransferSaga saga);

  void save(ResourceTransferSaga saga);

  Optional<ResourceTransferSaga> findByTransferId(long tenantId, long transferId);
}
