package com.company.alop.asset.api.dto;

import com.company.alop.asset.api.enums.MeterScope;
import com.company.alop.asset.api.enums.ReadingMode;
import com.company.alop.asset.api.enums.UtilityType;
import com.company.alop.asset.api.enums.UtilityUnit;
import java.math.BigDecimal;

public record RegisterMeterRequest(
    String meterNo, UtilityType utilityType, UtilityUnit unitCode, MeterScope meterScope,
    ReadingMode readingMode, BigDecimal multiplier, String serialNo) {
}
