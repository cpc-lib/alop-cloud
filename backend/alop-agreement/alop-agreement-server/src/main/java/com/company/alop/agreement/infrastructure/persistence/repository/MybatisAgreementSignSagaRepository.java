package com.company.alop.agreement.infrastructure.persistence.repository;

import com.company.alop.agreement.domain.repository.AgreementSignSagaRepository;
import com.company.alop.agreement.domain.saga.AgreementSignSaga;
import com.company.alop.agreement.infrastructure.persistence.converter.AgreementConverter;
import java.util.Objects;
import java.util.Optional;

public class MybatisAgreementSignSagaRepository implements AgreementSignSagaRepository {

  private final MybatisAgreementSessionSupport support;

  public MybatisAgreementSignSagaRepository(MybatisAgreementSessionSupport support) {
    this.support = Objects.requireNonNull(support, "support must not be null");
  }

  @Override
  public void create(AgreementSignSaga saga) {
    support.execute(mapper -> mapper.insertSignSaga(AgreementConverter.toEntity(saga)));
  }

  @Override
  public void save(AgreementSignSaga saga) {
    support.execute(mapper -> mapper.updateSignSaga(AgreementConverter.toEntity(saga)));
  }

  @Override
  public Optional<AgreementSignSaga> findByRequestId(long tenantId, String requestId) {
    return support.execute(mapper -> Optional.ofNullable(mapper.findSignSagaByRequestId(tenantId, requestId)))
        .map(AgreementConverter::toDomain);
  }

  @Override
  public Optional<AgreementSignSaga> findByAgreementId(long tenantId, long agreementId) {
    return support.execute(mapper -> Optional.ofNullable(mapper.findSignSagaByAgreementId(tenantId, agreementId)))
        .map(AgreementConverter::toDomain);
  }
}
