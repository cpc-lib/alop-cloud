package com.company.alop.billing.domain.policy;

import com.company.alop.billing.api.enums.CalculationType;
import com.company.alop.billing.domain.model.BillingDomainException;
import com.company.alop.billing.domain.propertyfee.PropertyFeeCalculator;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Policy for {@code PROPERTY_MANAGEMENT_FEE} preserving {@code chargeableAreaSnapshot}
 * and {@code rateVersion} inside an auditable {@link CalculationTrace}.
 */
public final class PropertyFeePolicy {

  public record Result(
      BigDecimal amount,
      BigDecimal chargeableAreaSnapshot,
      int rateVersion,
      CalculationTrace trace) {}

  private PropertyFeePolicy() {}

  public static Result calculate(
      CalculationType calculationType,
      BigDecimal chargeableAreaSnapshot,
      BigDecimal unitPrice,
      BigDecimal fixedAmount,
      BigDecimal rentAmount,
      BigDecimal percentage,
      int rateVersion,
      LocalDate periodStart,
      LocalDate periodEnd) {
    if (rateVersion <= 0) {
      throw new BillingDomainException("PROPERTY_FEE_RATE_VERSION_INVALID", "Rate version must be positive");
    }
    BigDecimal amount = PropertyFeeCalculator.calculate(
        calculationType, chargeableAreaSnapshot, unitPrice, fixedAmount, rentAmount, percentage,
        periodStart, periodEnd);
    CalculationTrace.Builder trace = CalculationTrace.builder("PROPERTY_FEE_POLICY")
        .attribute("calculationType", calculationType.name())
        .attribute("rateVersion", rateVersion)
        .attribute("periodStart", periodStart)
        .attribute("periodEnd", periodEnd);
    if (chargeableAreaSnapshot != null) {
      trace.attribute("chargeableAreaSnapshot", chargeableAreaSnapshot.toPlainString());
    }
    if (unitPrice != null) {
      trace.attribute("unitPrice", unitPrice.toPlainString());
    }
    trace.step(ChargeCalculationOrder.BASE, amount, amount, calculationType.name());
    return new Result(amount, chargeableAreaSnapshot, rateVersion, trace.build());
  }
}
