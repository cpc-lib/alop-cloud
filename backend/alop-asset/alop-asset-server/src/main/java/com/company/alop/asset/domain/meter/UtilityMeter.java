package com.company.alop.asset.domain.meter;

import com.company.alop.asset.api.enums.MeterScope;
import com.company.alop.asset.api.enums.ReadingMode;
import com.company.alop.asset.api.enums.UtilityType;
import com.company.alop.asset.api.enums.UtilityUnit;
import java.math.BigDecimal;

public record UtilityMeter(
    long id, long tenantId, String meterNo, UtilityType utilityType, UtilityUnit unit,
    MeterScope scope, ReadingMode readingMode, BigDecimal multiplier, String serialNo) {
  public UtilityMeter {
    if (id <= 0 || tenantId <= 0) throw new IllegalArgumentException("identifiers must be positive");
    if (meterNo == null || meterNo.isBlank()) throw new IllegalArgumentException("meterNo must not be blank");
    if (utilityType == null || unit == null || scope == null || readingMode == null) {
      throw new IllegalArgumentException("meter type, unit, scope and mode are required");
    }
    if ((utilityType == UtilityType.WATER && unit != UtilityUnit.M3)
        || (utilityType == UtilityType.ELECTRICITY && unit != UtilityUnit.KWH)) {
      throw new IllegalArgumentException("utility type and unit do not match");
    }
    if (multiplier == null || multiplier.signum() <= 0) throw new IllegalArgumentException("multiplier must be positive");
    meterNo = meterNo.trim();
  }
}
