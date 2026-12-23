package com.company.alop.agreement.domain.repository;

import com.company.alop.agreement.domain.agreement.Agreement;
import java.util.List;
import java.util.Optional;

/** Tenant-scoped agreement aggregate repository (optimistic CAS, no FOR UPDATE). */
public interface AgreementRepository {

  void create(Agreement agreement);

  Optional<Agreement> findById(long tenantId, long agreementId);

  Optional<Agreement> findByAgreementNo(long tenantId, String agreementNo);

  List<Agreement> listByTenant(long tenantId);

  List<Agreement> listByCustomer(long tenantId, long customerId);

  /** Updates only when stored version equals {@code expectedVersion}. */
  boolean save(Agreement agreement, int expectedVersion);
}
