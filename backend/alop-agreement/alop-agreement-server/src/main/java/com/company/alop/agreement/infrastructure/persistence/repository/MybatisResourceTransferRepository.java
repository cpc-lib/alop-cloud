package com.company.alop.agreement.infrastructure.persistence.repository;

import com.company.alop.agreement.domain.repository.ResourceTransferRepository;
import com.company.alop.agreement.domain.resourcetransfer.ResourceTransfer;
import com.company.alop.agreement.infrastructure.persistence.converter.AgreementConverter;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class MybatisResourceTransferRepository implements ResourceTransferRepository {

  private final MybatisAgreementSessionSupport support;

  public MybatisResourceTransferRepository(MybatisAgreementSessionSupport support) {
    this.support = Objects.requireNonNull(support, "support must not be null");
  }

  @Override
  public void create(ResourceTransfer transfer) {
    support.execute(mapper -> mapper.insertResourceTransfer(AgreementConverter.toEntity(transfer)));
  }

  @Override
  public Optional<ResourceTransfer> findById(long tenantId, long transferId) {
    return support.execute(mapper -> Optional.ofNullable(mapper.findResourceTransfer(tenantId, transferId)))
        .map(AgreementConverter::toDomain);
  }

  @Override
  public List<ResourceTransfer> listByAgreement(long tenantId, long agreementId) {
    return support.execute(mapper -> mapper.listResourceTransfers(tenantId, agreementId)).stream()
        .map(AgreementConverter::toDomain)
        .toList();
  }

  @Override
  public boolean save(ResourceTransfer transfer, int expectedVersion) {
    var entity = AgreementConverter.toEntity(transfer);
    Integer rows = support.execute(mapper -> mapper.updateResourceTransfer(entity, expectedVersion));
    return rows != null && rows == 1;
  }
}
