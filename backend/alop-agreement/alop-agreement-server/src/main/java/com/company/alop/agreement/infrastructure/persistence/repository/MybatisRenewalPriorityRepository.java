package com.company.alop.agreement.infrastructure.persistence.repository;

import com.company.alop.agreement.domain.renewal.RenewalPriority;
import com.company.alop.agreement.domain.repository.RenewalPriorityRepository;
import com.company.alop.agreement.infrastructure.persistence.converter.AgreementConverter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class MybatisRenewalPriorityRepository implements RenewalPriorityRepository {

  private final MybatisAgreementSessionSupport support;

  public MybatisRenewalPriorityRepository(MybatisAgreementSessionSupport support) {
    this.support = Objects.requireNonNull(support, "support must not be null");
  }

  @Override
  public void create(RenewalPriority priority) {
    support.execute(mapper -> mapper.insertRenewalPriority(AgreementConverter.toEntity(priority)));
  }

  @Override
  public void save(RenewalPriority priority) {
    support.execute(mapper -> mapper.updateRenewalPriority(AgreementConverter.toEntity(priority)));
  }

  @Override
  public Optional<RenewalPriority> findById(long tenantId, long priorityId) {
    return support.execute(mapper -> Optional.ofNullable(mapper.findRenewalPriority(tenantId, priorityId)))
        .map(AgreementConverter::toDomain);
  }

  @Override
  public List<RenewalPriority> listByAgreement(long tenantId, long agreementId) {
    return support.execute(mapper -> mapper.listRenewalPriorities(tenantId, agreementId)).stream()
        .map(AgreementConverter::toDomain)
        .toList();
  }
}
