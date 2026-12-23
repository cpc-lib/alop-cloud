package com.company.alop.agreement.domain.repository;

import com.company.alop.agreement.domain.saga.ResourceTransferSaga;
import java.util.Optional;

public interface ResourceTransferSagaRepository {

  void create(ResourceTransferSaga saga);

  void save(ResourceTransferSaga saga);

  Optional<ResourceTransferSaga> findByTransferId(long tenantId, long transferId);
}
