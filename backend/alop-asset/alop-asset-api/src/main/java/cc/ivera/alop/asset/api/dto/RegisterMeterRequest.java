package cc.ivera.alop.asset.api.dto;

import cc.ivera.alop.asset.api.enums.MeterScope;
import cc.ivera.alop.asset.api.enums.ReadingMode;
import cc.ivera.alop.asset.api.enums.UtilityType;
import cc.ivera.alop.asset.api.enums.UtilityUnit;
import java.math.BigDecimal;

public record RegisterMeterRequest(
    String meterNo, UtilityType utilityType, UtilityUnit unitCode, MeterScope meterScope,
    ReadingMode readingMode, BigDecimal multiplier, String serialNo) {
}
