package cc.ivera.alop.billing.domain.specification;

import cc.ivera.alop.billing.domain.utility.UtilityUsagePeriod;

public final class UtilityUsageBillableSpecification implements DomainSpecification<UtilityUsagePeriod> {
  @Override
  public boolean isSatisfiedBy(UtilityUsagePeriod usagePeriod) {
    return usagePeriod != null && usagePeriod.isBillable() && usagePeriod.tariffPlanId() > 0
        && usagePeriod.tariffVersion() > 0;
  }
}
