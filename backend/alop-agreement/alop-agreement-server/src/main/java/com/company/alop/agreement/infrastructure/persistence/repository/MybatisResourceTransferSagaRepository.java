package com.company.alop.agreement.infrastructure.persistence.repository;

import com.company.alop.agreement.domain.repository.ResourceTransferSagaRepository;
import com.company.alop.agreement.domain.saga.ResourceTransferSaga;
import com.company.alop.agreement.infrastructure.persistence.converter.AgreementConverter;
import java.util.Objects;
import java.util.Optional;

public class MybatisResourceTransferSagaRepository implements ResourceTransferSagaRepository {

  private final MybatisAgreementSessionSupport support;

  public MybatisResourceTransferSagaRepository(MybatisAgreementSessionSupport support) {
    this.support = Objects.requireNonNull(support, "support must not be null");
  }

  @Override
  public void create(ResourceTransferSaga saga) {
    support.execute(mapper -> mapper.insertTransferSaga(AgreementConverter.toEntity(saga)));
  }

  @Override
  public void save(ResourceTransferSaga saga) {
    support.execute(mapper -> mapper.updateTransferSaga(AgreementConverter.toEntity(saga)));
  }

  @Override
  public Optional<ResourceTransferSaga> findByTransferId(long tenantId, long transferId) {
    return support.execute(mapper ->
            Optional.ofNullable(mapper.findTransferSagaByTransferId(tenantId, transferId)))
        .map(AgreementConverter::toDomain);
  }
}
