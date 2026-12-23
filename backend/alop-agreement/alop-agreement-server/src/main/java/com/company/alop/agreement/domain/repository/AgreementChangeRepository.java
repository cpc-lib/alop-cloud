package com.company.alop.agreement.domain.repository;

import com.company.alop.agreement.domain.change.AgreementChange;
import java.util.List;
import java.util.Optional;

public interface AgreementChangeRepository {

  void create(AgreementChange change);

  void save(AgreementChange change);

  Optional<AgreementChange> findById(long tenantId, long changeId);

  List<AgreementChange> listByAgreement(long tenantId, long agreementId);
}
