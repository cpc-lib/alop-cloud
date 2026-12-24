package com.company.alop.billing.domain.policy;

import com.company.alop.billing.domain.model.BillingDomainException;
import com.company.alop.billing.domain.parkingfee.ParkingRentCalculator;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Policy for {@code PARKING_RENT} supporting both independent parking agreements and
 * bundled agreement items.
 */
public final class ParkingRentPolicy {

  public enum BindingMode {
    INDEPENDENT,
    BUNDLED
  }

  public record Result(
      BigDecimal amount,
      BindingMode bindingMode,
      long parkingSpaceId,
      CalculationTrace trace) {}

  private ParkingRentPolicy() {}

  public static Result calculate(
      long parkingSpaceId,
      BindingMode bindingMode,
      BigDecimal monthlyRent,
      LocalDate periodStart,
      LocalDate periodEnd) {
    if (parkingSpaceId <= 0 || bindingMode == null) {
      throw new BillingDomainException("PARKING_RENT_POLICY_INVALID", "Parking space and binding mode are required");
    }
    BigDecimal amount = ParkingRentCalculator.calculate(monthlyRent, periodStart, periodEnd);
    CalculationTrace trace = CalculationTrace.builder("PARKING_RENT_POLICY")
        .attribute("parkingSpaceId", parkingSpaceId)
        .attribute("bindingMode", bindingMode.name())
        .attribute("monthlyRent", monthlyRent.toPlainString())
        .attribute("periodStart", periodStart)
        .attribute("periodEnd", periodEnd)
        .step(ChargeCalculationOrder.BASE, monthlyRent, amount, "30-day proration")
        .build();
    return new Result(amount, bindingMode, parkingSpaceId, trace);
  }
}
