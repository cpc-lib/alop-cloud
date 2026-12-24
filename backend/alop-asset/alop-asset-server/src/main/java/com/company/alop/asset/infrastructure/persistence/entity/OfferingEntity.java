package com.company.alop.asset.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;

public record OfferingEntity(
    long id,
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
    Long maxDurationMinutes,
    String status,
    int version) {
}
