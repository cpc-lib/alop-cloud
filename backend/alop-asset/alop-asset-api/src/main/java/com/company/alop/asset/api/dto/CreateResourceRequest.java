package com.company.alop.asset.api.dto;

import java.math.BigDecimal;

public record CreateResourceRequest(
    long assetId, Long spaceId, String resourceCode, String resourceName,
    String resourceType, BigDecimal area, Integer capacity, boolean rentable, boolean sellable) {
}
