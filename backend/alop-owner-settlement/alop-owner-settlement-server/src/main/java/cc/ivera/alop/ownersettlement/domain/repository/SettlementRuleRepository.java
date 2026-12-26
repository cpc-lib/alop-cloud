package cc.ivera.alop.ownersettlement.domain.repository;

import cc.ivera.alop.ownersettlement.domain.settlementrule.SettlementRule;
import java.util.List;
import java.util.Optional;

public interface SettlementRuleRepository {
  SettlementRule save(SettlementRule rule);
  Optional<SettlementRule> findById(long tenantId, long ruleId);
  List<SettlementRule> findByAgreement(long tenantId, long agreementId);
  List<SettlementRule> findByTenant(long tenantId);
}
