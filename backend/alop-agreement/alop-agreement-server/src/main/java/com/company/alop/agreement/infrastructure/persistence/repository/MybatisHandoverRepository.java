package com.company.alop.agreement.infrastructure.persistence.repository;

import com.company.alop.agreement.domain.handover.HandoverItem;
import com.company.alop.agreement.domain.handover.HandoverOrder;
import com.company.alop.agreement.domain.repository.HandoverRepository;
import com.company.alop.agreement.infrastructure.persistence.converter.AgreementConverter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class MybatisHandoverRepository implements HandoverRepository {

  private final MybatisAgreementSessionSupport support;

  public MybatisHandoverRepository(MybatisAgreementSessionSupport support) {
    this.support = Objects.requireNonNull(support, "support must not be null");
  }

  @Override
  public void create(HandoverOrder order) {
    support.execute(mapper -> mapper.insertHandoverOrder(AgreementConverter.toEntity(order)));
  }

  @Override
  public void addItem(HandoverItem item) {
    support.execute(mapper -> mapper.insertHandoverItem(AgreementConverter.toEntity(item)));
  }

  @Override
  public void save(HandoverOrder order) {
    support.execute(mapper -> mapper.updateHandoverOrder(AgreementConverter.toEntity(order)));
  }

  @Override
  public Optional<HandoverOrder> findById(long tenantId, long handoverId) {
    return support.execute(mapper -> {
      var orderEntity = mapper.findHandoverOrder(tenantId, handoverId);
      if (orderEntity == null) return Optional.<HandoverOrder>empty();
      List<HandoverItem> items = mapper.listHandoverItems(tenantId, handoverId).stream()
          .map(AgreementConverter::toDomain)
          .toList();
      return Optional.of(AgreementConverter.toDomain(orderEntity, items));
    });
  }

  @Override
  public List<HandoverOrder> listByAgreement(long tenantId, long agreementId) {
    return support.execute(mapper -> mapper.listHandoverOrders(tenantId, agreementId)).stream()
        .map(entity -> {
          List<HandoverItem> items = support.execute(m -> m.listHandoverItems(tenantId, entity.id)).stream()
              .map(AgreementConverter::toDomain)
              .toList();
          return AgreementConverter.toDomain(entity, items);
        })
        .toList();
  }
}
