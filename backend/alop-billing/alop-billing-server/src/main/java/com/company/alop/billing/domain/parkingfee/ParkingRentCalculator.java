package com.company.alop.billing.domain.parkingfee;

import com.company.alop.billing.domain.model.BillingDomainException;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;

public final class ParkingRentCalculator {
  private ParkingRentCalculator() {}

  public static BigDecimal calculate(BigDecimal monthlyRent, LocalDate periodStart, LocalDate periodEnd) {
    if (monthlyRent == null || monthlyRent.signum() < 0 || periodStart == null || periodEnd == null
        || periodEnd.isBefore(periodStart)) {
      throw new BillingDomainException("PARKING_RENT_INVALID", "Parking rent inputs are invalid");
    }
    long days = ChronoUnit.DAYS.between(periodStart, periodEnd) + 1;
    return monthlyRent.multiply(BigDecimal.valueOf(days))
        .divide(BigDecimal.valueOf(30), 2, RoundingMode.HALF_UP);
  }
}
