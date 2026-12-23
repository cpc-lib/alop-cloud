package com.company.alop.agreement.domain.repository;

import com.company.alop.agreement.domain.party.AgreementParty;
import java.util.List;
import java.util.Optional;

public interface AgreementPartyRepository {

  void create(AgreementParty party);

  Optional<AgreementParty> findById(long tenantId, long partyId);

  List<AgreementParty> listByAgreement(long tenantId, long agreementId, boolean includeRemoved);

  boolean update(AgreementParty party, int expectedVersion);
}
