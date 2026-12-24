package com.company.alop.billing.domain.repository;

import com.company.alop.billing.domain.billingrule.BillingRule;
import java.util.List;
import java.util.Optional;

public interface BillingRuleRepository {

  Optional<BillingRule> findById(long tenantId, long ruleId);

  List<BillingRule> listActiveByAgreement(long tenantId, long agreementId);

  void save(BillingRule rule);
}
