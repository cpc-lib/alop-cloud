package com.company.alop.billing.domain.repository;

import com.company.alop.billing.domain.billingplan.BillingPlan;
import java.util.Optional;

public interface BillingPlanRepository {

  Optional<BillingPlan> findByAgreementAndVersion(long tenantId, long agreementId, int planVersion);

  void save(BillingPlan plan);
}
