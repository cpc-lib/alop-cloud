package cc.ivera.alop.asset.api.dto;

import cc.ivera.alop.asset.api.enums.AllocationMethod;
import java.math.BigDecimal;
import java.time.Instant;

public record BindMeterRequest(
    Long assetId, Long spaceId, Long resourceUnitId, AllocationMethod allocationMethod,
    BigDecimal allocationRatio, Instant effectiveFrom, Instant effectiveTo) {
}
