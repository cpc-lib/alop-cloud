package com.company.alop.asset.application.command;

import java.math.BigDecimal;
import java.util.Objects;

public record CreateValuationCommand(
    long tenantId,
    long assetId,
    Long resourceUnitId,
    String valuationNo,
    String valuationMethod,
    BigDecimal assessedAmount,
    String currency,
    String valuator) {
  public CreateValuationCommand {
    if (tenantId <= 0 || assetId <= 0) throw new IllegalArgumentException("identifiers must be positive");
    if (resourceUnitId != null && resourceUnitId <= 0) throw new IllegalArgumentException("resourceUnitId must be positive");
    if (valuationNo == null || valuationNo.isBlank()) throw new IllegalArgumentException("valuationNo must not be blank");
    if (valuationMethod == null || valuationMethod.isBlank()) throw new IllegalArgumentException("valuationMethod must not be blank");
    Objects.requireNonNull(assessedAmount, "assessedAmount must not be null");
    if (assessedAmount.signum() <= 0) throw new IllegalArgumentException("assessedAmount must be positive");
    if (currency == null || currency.isBlank()) throw new IllegalArgumentException("currency must not be blank");
    if (valuator == null || valuator.isBlank()) throw new IllegalArgumentException("valuator must not be blank");
    valuationNo = valuationNo.trim();
    valuationMethod = valuationMethod.trim();
    currency = currency.trim();
    valuator = valuator.trim();
  }
}
