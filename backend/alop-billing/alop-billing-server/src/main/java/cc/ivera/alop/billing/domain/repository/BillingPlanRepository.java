package cc.ivera.alop.billing.domain.repository;

import cc.ivera.alop.billing.domain.billingplan.BillingPlan;
import java.util.Optional;

public interface BillingPlanRepository {

  Optional<BillingPlan> findByAgreementAndVersion(long tenantId, long agreementId, int planVersion);

  void save(BillingPlan plan);
}
