package com.company.alop.finance.domain.repository;

import com.company.alop.finance.domain.securitydeposit.SecurityDepositAccount;
import java.util.Optional;

public interface SecurityDepositRepository {

  Optional<SecurityDepositAccount> findDeposit(long tenantId, long accountId);

  Optional<SecurityDepositAccount> findDepositByAgreement(long tenantId, long agreementId);

  void save(SecurityDepositAccount account);
}
