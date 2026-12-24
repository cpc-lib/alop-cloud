package com.company.alop.billing.application.command;

import com.company.alop.billing.domain.policy.ParkingRentPolicy;
import java.math.BigDecimal;
import java.time.LocalDate;

public record CalculateParkingRentCommand(
    long tenantId,
    long agreementId,
    long parkingSpaceId,
    ParkingRentPolicy.BindingMode bindingMode,
    BigDecimal monthlyRent,
    LocalDate periodStart,
    LocalDate periodEnd) {
  public CalculateParkingRentCommand {
    if (tenantId <= 0 || agreementId <= 0 || parkingSpaceId <= 0 || bindingMode == null
        || monthlyRent == null || monthlyRent.signum() < 0
        || periodStart == null || periodEnd == null || periodEnd.isBefore(periodStart)) {
      throw new IllegalArgumentException("Invalid CalculateParkingRentCommand");
    }
  }
}
