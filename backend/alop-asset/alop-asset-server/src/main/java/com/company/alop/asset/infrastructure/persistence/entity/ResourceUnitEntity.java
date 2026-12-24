package com.company.alop.asset.infrastructure.persistence.entity;

import java.math.BigDecimal;

public record ResourceUnitEntity(
    long id,
    long tenantId,
    long assetId,
    Long spaceId,
    String resourceCode,
    String resourceName,
    String resourceType,
    BigDecimal area,
    Integer capacity,
    boolean rentable,
    boolean sellable,
    String physicalStatus,
    String saleStatus,
    int version) {
}
