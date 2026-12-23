package com.company.alop.asset.domain.resourceunit;

import com.company.alop.asset.api.enums.ResourcePhysicalStatus;
import com.company.alop.asset.api.enums.ResourceSaleStatus;
import com.company.alop.asset.domain.model.ScheduleInterval;
import java.math.BigDecimal;

public record ResourceUnit(
    long id, long tenantId, long assetId, Long spaceId, String code, String name, String type,
    BigDecimal area, Integer capacity, boolean rentable, boolean sellable,
    ResourcePhysicalStatus physicalStatus, ResourceSaleStatus saleStatus, int version) {
  public ResourceUnit {
    if (id <= 0 || tenantId <= 0 || assetId <= 0) throw new IllegalArgumentException("identifiers must be positive");
    if (code == null || code.isBlank() || name == null || name.isBlank() || type == null || type.isBlank()) {
      throw new IllegalArgumentException("resource code, name and type are required");
    }
    if (area != null && area.signum() < 0) throw new IllegalArgumentException("area must not be negative");
    if (capacity != null && capacity < 0) throw new IllegalArgumentException("capacity must not be negative");
    if (version < 0) throw new IllegalArgumentException("version must not be negative");
    code = code.trim(); name = name.trim(); type = type.trim();
  }

  public boolean isReservable() {
    return rentable && physicalStatus == ResourcePhysicalStatus.AVAILABLE
        && saleStatus != ResourceSaleStatus.SOLD && saleStatus != ResourceSaleStatus.SALE_RESERVED;
  }

  public boolean isAvailable(ScheduleInterval requested) {
    return requested != null && isReservable();
  }
}
