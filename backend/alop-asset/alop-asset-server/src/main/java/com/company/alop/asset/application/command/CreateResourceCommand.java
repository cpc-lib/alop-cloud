package com.company.alop.asset.application.command;

import java.math.BigDecimal;

public record CreateResourceCommand(
    long tenantId,
    long assetId,
    Long spaceId,
    String resourceCode,
    String resourceName,
    String resourceType,
    BigDecimal area,
    Integer capacity,
    boolean rentable,
    boolean sellable) {
  public CreateResourceCommand {
    if (tenantId <= 0 || assetId <= 0) throw new IllegalArgumentException("tenantId and assetId must be positive");
    if (spaceId != null && spaceId <= 0) throw new IllegalArgumentException("spaceId must be positive");
    if (resourceCode == null || resourceCode.isBlank()) throw new IllegalArgumentException("resourceCode must not be blank");
    if (resourceName == null || resourceName.isBlank()) throw new IllegalArgumentException("resourceName must not be blank");
    if (resourceType == null || resourceType.isBlank()) throw new IllegalArgumentException("resourceType must not be blank");
    if (area != null && area.signum() < 0) throw new IllegalArgumentException("area must not be negative");
    if (capacity != null && capacity < 0) throw new IllegalArgumentException("capacity must not be negative");
    resourceCode = resourceCode.trim();
    resourceName = resourceName.trim();
    resourceType = resourceType.trim();
  }
}
