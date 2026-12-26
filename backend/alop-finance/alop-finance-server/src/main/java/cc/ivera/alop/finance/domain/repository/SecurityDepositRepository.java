package cc.ivera.alop.finance.domain.repository;

import cc.ivera.alop.finance.domain.securitydeposit.SecurityDepositAccount;
import java.util.Optional;

public interface SecurityDepositRepository {

  Optional<SecurityDepositAccount> findDeposit(long tenantId, long accountId);

  Optional<SecurityDepositAccount> findDepositByAgreement(long tenantId, long agreementId);

  void save(SecurityDepositAccount account);
}
