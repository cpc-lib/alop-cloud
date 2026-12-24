package com.company.alop.billing.domain.repository;

import com.company.alop.billing.domain.tariff.UtilityTariffPlan;
import java.util.Optional;

public interface UtilityTariffPlanRepository {

  Optional<UtilityTariffPlan> findById(long tenantId, long tariffPlanId);

  int nextVersionNo(long tenantId, String tariffCode);

  void save(UtilityTariffPlan plan, String utilityType);
}
