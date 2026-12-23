package com.company.alop.agreement.infrastructure.persistence.repository;

import com.company.alop.agreement.domain.agreement.Agreement;
import com.company.alop.agreement.domain.repository.AgreementRepository;
import com.company.alop.agreement.infrastructure.persistence.converter.AgreementConverter;
import com.company.alop.agreement.infrastructure.persistence.entity.AgreementEntity;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/** MyBatis-Plus + XML agreement repository with optimistic version CAS. */
public class MybatisAgreementRepository implements AgreementRepository {

  private final MybatisAgreementSessionSupport support;

  public MybatisAgreementRepository(MybatisAgreementSessionSupport support) {
    this.support = Objects.requireNonNull(support, "support must not be null");
  }

  @Override
  public void create(Agreement agreement) {
    support.execute(mapper -> mapper.insertAgreement(AgreementConverter.toEntity(agreement)));
  }

  @Override
  public Optional<Agreement> findById(long tenantId, long agreementId) {
    return support.execute(mapper -> Optional.ofNullable(mapper.findAgreementById(tenantId, agreementId)))
        .map(AgreementConverter::toDomain);
  }

  @Override
  public Optional<Agreement> findByAgreementNo(long tenantId, String agreementNo) {
    return support.execute(mapper -> Optional.ofNullable(mapper.findAgreementByNo(tenantId, agreementNo)))
        .map(AgreementConverter::toDomain);
  }

  @Override
  public List<Agreement> listByTenant(long tenantId) {
    return support.execute(mapper -> mapper.listAgreementsByTenant(tenantId)).stream()
        .map(AgreementConverter::toDomain)
        .toList();
  }

  @Override
  public List<Agreement> listByCustomer(long tenantId, long customerId) {
    return support.execute(mapper -> mapper.listAgreementsByCustomer(tenantId, customerId)).stream()
        .map(AgreementConverter::toDomain)
        .toList();
  }

  @Override
  public boolean save(Agreement agreement, int expectedVersion) {
    AgreementEntity entity = AgreementConverter.toEntity(agreement);
    Integer rows = support.execute(mapper -> mapper.updateAgreement(entity, expectedVersion));
    return rows != null && rows == 1;
  }
}
