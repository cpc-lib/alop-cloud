package com.company.alop.asset.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;

public record ValuationEntity(
    long id,
    long tenantId,
    long assetId,
    Long resourceUnitId,
    String valuationNo,
    String valuationMethod,
    BigDecimal assessedAmount,
    String currency,
    String valuator,
    Instant valuatedAt,
    Instant validUntil,
    String status,
    int version) {
}
