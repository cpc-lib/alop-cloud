package com.company.alop.agreement.infrastructure.persistence.repository;

import com.company.alop.agreement.domain.item.AgreementItem;
import com.company.alop.agreement.domain.repository.AgreementItemRepository;
import com.company.alop.agreement.infrastructure.persistence.converter.AgreementConverter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class MybatisAgreementItemRepository implements AgreementItemRepository {

  private final MybatisAgreementSessionSupport support;

  public MybatisAgreementItemRepository(MybatisAgreementSessionSupport support) {
    this.support = Objects.requireNonNull(support, "support must not be null");
  }

  @Override
  public void create(AgreementItem item) {
    support.execute(mapper -> mapper.insertAgreementItem(AgreementConverter.toEntity(item)));
  }

  @Override
  public void save(AgreementItem item) {
    support.execute(mapper -> mapper.updateAgreementItem(AgreementConverter.toEntity(item)));
  }

  @Override
  public List<AgreementItem> listByAgreement(long tenantId, long agreementId) {
    return support.execute(mapper -> mapper.listAgreementItems(tenantId, agreementId)).stream()
        .map(AgreementConverter::toDomain)
        .toList();
  }

  @Override
  public Optional<AgreementItem> findById(long tenantId, long itemId) {
    return support.execute(mapper -> Optional.ofNullable(mapper.findAgreementItem(tenantId, itemId)))
        .map(AgreementConverter::toDomain);
  }
}
