package com.company.alop.asset.application.command;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

public record CreateOfferingCommand(
    long tenantId,
    long resourceUnitId,
    String offeringType,
    String currency,
    BigDecimal basePrice,
    BigDecimal guidancePrice,
    BigDecimal minimumPrice,
    Instant validFrom,
    Instant validTo,
    Long minDurationMinutes,
    Long maxDurationMinutes) {
  public CreateOfferingCommand {
    if (tenantId <= 0 || resourceUnitId <= 0) throw new IllegalArgumentException("identifiers must be positive");
    if (offeringType == null || offeringType.isBlank()) throw new IllegalArgumentException("offeringType must not be blank");
    if (currency == null || currency.isBlank()) throw new IllegalArgumentException("currency must not be blank");
    Objects.requireNonNull(basePrice, "basePrice must not be null");
    if (basePrice.signum() <= 0) throw new IllegalArgumentException("basePrice must be positive");
    Objects.requireNonNull(validFrom, "validFrom must not be null");
    if (validTo != null && !validTo.isAfter(validFrom)) throw new IllegalArgumentException("validTo must be after validFrom");
    offeringType = offeringType.trim();
    currency = currency.trim();
  }
}
