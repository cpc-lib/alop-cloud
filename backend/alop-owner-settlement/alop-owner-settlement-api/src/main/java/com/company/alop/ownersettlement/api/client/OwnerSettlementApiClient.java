package com.company.alop.ownersettlement.api.client;

import com.company.alop.ownersettlement.api.dto.EligibilityPreviewDto;
import com.company.alop.ownersettlement.api.dto.OwnerEarningsByAssetDto;
import com.company.alop.ownersettlement.api.dto.OwnerSettlement360Dto;
import com.company.alop.ownersettlement.api.dto.OwnerSettlementBatchDto;
import com.company.alop.ownersettlement.api.dto.OwnerStatementDto;
import com.company.alop.ownersettlement.api.dto.PropertyOwnerDto;
import com.company.alop.ownersettlement.api.enums.OwnerSettlementStatus;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

/** Cross-service contract interface exposed by {@code alop-owner-settlement-api}. */
public interface OwnerSettlementApiClient {

  Optional<PropertyOwnerDto> getOwner(long tenantId, long ownerId);

  List<PropertyOwnerDto> listOwners(long tenantId);

  Optional<OwnerSettlementBatchDto> getBatch(long tenantId, long batchId);

  List<OwnerSettlementBatchDto> listBatches(long tenantId, Long ownerId, OwnerSettlementStatus status);

  Optional<OwnerStatementDto> getStatement(long tenantId, long statementId);

  Optional<OwnerSettlement360Dto> getOwnerSettlement360(long tenantId, long ownerId);

  EligibilityPreviewDto previewEligibility(long tenantId, long ownerId, LocalDate periodStart, LocalDate periodEnd);

  OwnerEarningsByAssetDto getOwnerEarningsByAsset(
      long tenantId, long assetId, LocalDate periodStart, LocalDate periodEnd);
}
