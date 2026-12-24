package com.company.alop.ownersettlement.api.dto;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Asset-level owner earnings summary for OwnerEarningsByAsset query. */
public record OwnerEarningsByAssetDto(
    long tenantId,
    long assetId,
    LocalDate periodStart,
    LocalDate periodEnd,
    BigDecimal grossEligibleAmount,
    BigDecimal deductionAmount,
    BigDecimal netPayableAmount,
    String currency,
    int itemCount) {}
