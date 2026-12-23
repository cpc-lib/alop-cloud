package com.company.alop.asset.domain.meter;

import com.company.alop.asset.api.enums.AllocationMethod;
import com.company.alop.asset.domain.model.ScheduleInterval;
import java.math.BigDecimal;

public record MeterBinding(
    long id, long tenantId, long meterId, Long assetId, Long spaceId, Long resourceUnitId,
    AllocationMethod allocationMethod, BigDecimal allocationRatio, ScheduleInterval effectivePeriod) {
  public MeterBinding {
    if (id <= 0 || tenantId <= 0 || meterId <= 0) throw new IllegalArgumentException("identifiers must be positive");
    if (assetId == null && spaceId == null && resourceUnitId == null) {
      throw new IllegalArgumentException("binding target is required");
    }
    if (allocationMethod == null || effectivePeriod == null) throw new IllegalArgumentException("binding rule is required");
    if (allocationRatio != null && (allocationRatio.signum() < 0 || allocationRatio.compareTo(BigDecimal.ONE) > 0)) {
      throw new IllegalArgumentException("allocationRatio must be between 0 and 1");
    }
    if (allocationMethod == AllocationMethod.FIXED_RATIO && allocationRatio == null) {
      throw new IllegalArgumentException("FIXED_RATIO requires allocationRatio");
    }
  }
}
