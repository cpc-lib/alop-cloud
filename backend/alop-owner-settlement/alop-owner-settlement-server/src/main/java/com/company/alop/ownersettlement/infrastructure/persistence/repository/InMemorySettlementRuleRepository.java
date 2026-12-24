package com.company.alop.ownersettlement.infrastructure.persistence.repository;

import com.company.alop.ownersettlement.domain.repository.SettlementRuleRepository;
import com.company.alop.ownersettlement.domain.settlementrule.SettlementRule;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

public final class InMemorySettlementRuleRepository implements SettlementRuleRepository {

  private final Map<String, SettlementRule> store = new ConcurrentHashMap<>();

  @Override
  public SettlementRule save(SettlementRule rule) {
    store.put(rule.tenantId() + ":" + rule.id(), rule);
    return rule;
  }

  @Override
  public Optional<SettlementRule> findById(long tenantId, long ruleId) {
    return Optional.ofNullable(store.get(tenantId + ":" + ruleId));
  }

  @Override
  public List<SettlementRule> findByAgreement(long tenantId, long agreementId) {
    return store.values().stream()
        .filter(r -> r.tenantId() == tenantId && r.ownerOperatingAgreementId() == agreementId)
        .toList();
  }

  @Override
  public List<SettlementRule> findByTenant(long tenantId) {
    return store.values().stream().filter(r -> r.tenantId() == tenantId).toList();
  }
}
