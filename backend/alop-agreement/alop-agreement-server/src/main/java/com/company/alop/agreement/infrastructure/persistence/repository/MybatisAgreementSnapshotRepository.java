package com.company.alop.agreement.infrastructure.persistence.repository;

import com.company.alop.agreement.domain.repository.AgreementSnapshotRepository;
import com.company.alop.agreement.domain.snapshot.AgreementSnapshot;
import com.company.alop.agreement.infrastructure.persistence.converter.AgreementConverter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class MybatisAgreementSnapshotRepository implements AgreementSnapshotRepository {

  private final MybatisAgreementSessionSupport support;

  public MybatisAgreementSnapshotRepository(MybatisAgreementSessionSupport support) {
    this.support = Objects.requireNonNull(support, "support must not be null");
  }

  @Override
  public void create(AgreementSnapshot snapshot) {
    support.execute(mapper -> mapper.insertAgreementSnapshot(AgreementConverter.toEntity(snapshot)));
  }

  @Override
  public List<AgreementSnapshot> listByAgreement(long tenantId, long agreementId) {
    return support.execute(mapper -> mapper.listAgreementSnapshots(tenantId, agreementId)).stream()
        .map(AgreementConverter::toDomain)
        .toList();
  }

  @Override
  public Optional<AgreementSnapshot> findLatest(
      long tenantId, long agreementId, String snapshotType) {
    return support.execute(mapper ->
            Optional.ofNullable(mapper.findLatestAgreementSnapshot(tenantId, agreementId, snapshotType)))
        .map(AgreementConverter::toDomain);
  }
}
