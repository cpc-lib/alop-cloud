package com.company.alop.ownersettlement.api.dto;

import java.util.List;

/** Aggregated 360-degree view for OwnerSettlement360 query. */
public record OwnerSettlement360Dto(
    PropertyOwnerDto owner,
    List<OwnerOperatingAgreementDto> agreements,
    List<SettlementRuleDto> rules,
    List<OwnerSettlementBatchDto> batches,
    List<OwnerStatementDto> statements,
    List<OwnerPayableLinkDto> payableLinks) {}
