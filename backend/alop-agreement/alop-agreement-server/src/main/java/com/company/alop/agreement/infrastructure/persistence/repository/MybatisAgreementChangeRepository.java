package com.company.alop.agreement.infrastructure.persistence.repository;

import com.company.alop.agreement.domain.change.AgreementChange;
import com.company.alop.agreement.domain.repository.AgreementChangeRepository;
import com.company.alop.agreement.infrastructure.persistence.converter.AgreementConverter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class MybatisAgreementChangeRepository implements AgreementChangeRepository {

  private final MybatisAgreementSessionSupport support;

  public MybatisAgreementChangeRepository(MybatisAgreementSessionSupport support) {
    this.support = Objects.requireNonNull(support, "support must not be null");
  }

  @Override
  public void create(AgreementChange change) {
    support.execute(mapper -> mapper.insertAgreementChange(AgreementConverter.toEntity(change)));
  }

  @Override
  public void save(AgreementChange change) {
    support.execute(mapper -> mapper.updateAgreementChange(AgreementConverter.toEntity(change)));
  }

  @Override
  public Optional<AgreementChange> findById(long tenantId, long changeId) {
    return support.execute(mapper -> Optional.ofNullable(mapper.findAgreementChange(tenantId, changeId)))
        .map(AgreementConverter::toDomain);
  }

  @Override
  public List<AgreementChange> listByAgreement(long tenantId, long agreementId) {
    return support.execute(mapper -> mapper.listAgreementChanges(tenantId, agreementId)).stream()
        .map(AgreementConverter::toDomain)
        .toList();
  }
}
