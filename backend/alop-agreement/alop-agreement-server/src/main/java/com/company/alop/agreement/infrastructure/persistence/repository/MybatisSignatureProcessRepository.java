package com.company.alop.agreement.infrastructure.persistence.repository;

import com.company.alop.agreement.domain.repository.SignatureProcessRepository;
import com.company.alop.agreement.domain.signature.SignatureProcess;
import com.company.alop.agreement.infrastructure.persistence.converter.AgreementConverter;
import java.util.Objects;
import java.util.Optional;

public class MybatisSignatureProcessRepository implements SignatureProcessRepository {

  private final MybatisAgreementSessionSupport support;

  public MybatisSignatureProcessRepository(MybatisAgreementSessionSupport support) {
    this.support = Objects.requireNonNull(support, "support must not be null");
  }

  @Override
  public void create(SignatureProcess process) {
    support.execute(mapper -> mapper.insertSignatureProcess(AgreementConverter.toEntity(process)));
  }

  @Override
  public void save(SignatureProcess process) {
    support.execute(mapper -> mapper.updateSignatureProcess(AgreementConverter.toEntity(process)));
  }

  @Override
  public Optional<SignatureProcess> findByAgreementId(long tenantId, long agreementId) {
    return support.execute(mapper ->
            Optional.ofNullable(mapper.findSignatureProcessByAgreement(tenantId, agreementId)))
        .map(AgreementConverter::toDomain);
  }
}
