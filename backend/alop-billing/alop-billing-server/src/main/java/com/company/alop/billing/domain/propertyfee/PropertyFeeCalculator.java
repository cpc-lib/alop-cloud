package com.company.alop.billing.domain.propertyfee;

import com.company.alop.billing.api.enums.CalculationType;
import com.company.alop.billing.domain.model.BillingDomainException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

public final class PropertyFeeCalculator {
  private PropertyFeeCalculator() {}

  public static BigDecimal calculate(CalculationType type, BigDecimal chargeableAreaSnapshot,
      BigDecimal unitPrice, BigDecimal fixedAmount, BigDecimal rentAmount, BigDecimal percentage,
      LocalDate periodStart, LocalDate periodEnd) {
    if (type == null || periodStart == null || periodEnd == null || periodEnd.isBefore(periodStart)) {
      throw new BillingDomainException("PROPERTY_FEE_BASIS_REQUIRED", "Property fee period is invalid");
    }
    BigDecimal result;
    switch (type) {
      case PER_AREA_PER_MONTH -> result = required(chargeableAreaSnapshot, "chargeable area")
          .multiply(required(unitPrice, "unit price"))
          .multiply(monthFraction(periodStart, periodEnd));
      case FIXED_PERIOD, PER_RESOURCE_PERIOD -> result = required(fixedAmount, "fixed amount");
      case PERCENTAGE_OF_RENT -> result = required(rentAmount, "rent amount")
          .multiply(required(percentage, "percentage"));
      default -> throw new BillingDomainException("PROPERTY_FEE_RATE_INVALID", "Unsupported property fee type");
    }
    if (result.signum() < 0) {
      throw new BillingDomainException("PROPERTY_FEE_RATE_INVALID", "Property fee cannot be negative");
    }
    return result.setScale(2, RoundingMode.HALF_UP);
  }

  private static BigDecimal monthFraction(LocalDate start, LocalDate end) {
    long days = ChronoUnit.DAYS.between(start, end) + 1;
    return BigDecimal.valueOf(days).divide(BigDecimal.valueOf(30), 8, RoundingMode.HALF_UP);
  }

  private static BigDecimal required(BigDecimal value, String name) {
    if (value == null || value.signum() < 0) {
      throw new BillingDomainException("PROPERTY_FEE_BASIS_REQUIRED", name + " is required and non-negative");
    }
    return value;
  }
}
