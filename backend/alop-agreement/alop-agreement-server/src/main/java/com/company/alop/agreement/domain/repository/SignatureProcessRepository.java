package com.company.alop.agreement.domain.repository;

import com.company.alop.agreement.domain.signature.SignatureProcess;
import java.util.Optional;

public interface SignatureProcessRepository {

  void create(SignatureProcess process);

  void save(SignatureProcess process);

  Optional<SignatureProcess> findByAgreementId(long tenantId, long agreementId);
}
