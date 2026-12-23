package com.company.alop.agreement.infrastructure.persistence.repository;

import com.company.alop.agreement.domain.party.AgreementParty;
import com.company.alop.agreement.domain.repository.AgreementPartyRepository;
import com.company.alop.agreement.infrastructure.persistence.converter.AgreementConverter;
import com.company.alop.agreement.infrastructure.persistence.entity.AgreementPartyEntity;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public class MybatisAgreementPartyRepository implements AgreementPartyRepository {

  private final MybatisAgreementSessionSupport support;

  public MybatisAgreementPartyRepository(MybatisAgreementSessionSupport support) {
    this.support = Objects.requireNonNull(support, "support must not be null");
  }

  @Override
  public void create(AgreementParty party) {
    support.execute(mapper -> mapper.insertAgreementParty(AgreementConverter.toEntity(party)));
  }

  @Override
  public Optional<AgreementParty> findById(long tenantId, long partyId) {
    return support.execute(mapper -> Optional.ofNullable(mapper.findAgreementParty(tenantId, partyId)))
        .map(AgreementConverter::toDomain);
  }

  @Override
  public List<AgreementParty> listByAgreement(
      long tenantId, long agreementId, boolean includeRemoved) {
    return support.execute(mapper ->
            mapper.listAgreementParties(tenantId, agreementId, includeRemoved)).stream()
        .map(AgreementConverter::toDomain)
        .toList();
  }

  @Override
  public boolean update(AgreementParty party, int expectedVersion) {
    AgreementPartyEntity entity = AgreementConverter.toEntity(party);
    Integer rows = support.execute(mapper -> mapper.updateAgreementParty(entity, expectedVersion));
    return rows != null && rows == 1;
  }
}
