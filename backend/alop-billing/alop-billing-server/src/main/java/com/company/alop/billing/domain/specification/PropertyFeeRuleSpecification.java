package com.company.alop.billing.domain.specification;

import com.company.alop.billing.api.enums.CalculationType;
import java.math.BigDecimal;

public final class PropertyFeeRuleSpecification implements DomainSpecification<PropertyFeeRuleSpecification.Input> {
  public record Input(CalculationType type, BigDecimal chargeableAreaSnapshot, BigDecimal unitPrice,
      BigDecimal fixedAmount, BigDecimal rentAmount, BigDecimal percentage, int billingCycleMonths) {}

  @Override
  public boolean isSatisfiedBy(Input input) {
    if (input == null || input.type() == null || input.billingCycleMonths() < 1 || input.billingCycleMonths() > 12) {
      return false;
    }
    return switch (input.type()) {
      case PER_AREA_PER_MONTH -> positive(input.chargeableAreaSnapshot()) && positive(input.unitPrice());
      case FIXED_PERIOD, PER_RESOURCE_PERIOD -> nonNegative(input.fixedAmount());
      case PERCENTAGE_OF_RENT -> nonNegative(input.rentAmount()) && nonNegative(input.percentage());
    };
  }

  private static boolean positive(BigDecimal value) { return value != null && value.signum() > 0; }
  private static boolean nonNegative(BigDecimal value) { return value != null && value.signum() >= 0; }
}
