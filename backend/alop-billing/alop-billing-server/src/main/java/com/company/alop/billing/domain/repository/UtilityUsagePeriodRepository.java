package com.company.alop.billing.domain.repository;

import com.company.alop.billing.domain.utility.UtilityUsagePeriod;
import java.util.Optional;

public interface UtilityUsagePeriodRepository {

  Optional<UtilityUsagePeriod> findById(long tenantId, long usagePeriodId);

  void save(UtilityUsagePeriod period);
}
