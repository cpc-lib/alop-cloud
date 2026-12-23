package com.company.alop.agreement.domain.repository;

import com.company.alop.agreement.domain.saga.AgreementSignSaga;
import java.util.Optional;

public interface AgreementSignSagaRepository {

  void create(AgreementSignSaga saga);

  void save(AgreementSignSaga saga);

  Optional<AgreementSignSaga> findByRequestId(long tenantId, String requestId);

  Optional<AgreementSignSaga> findByAgreementId(long tenantId, long agreementId);
}
