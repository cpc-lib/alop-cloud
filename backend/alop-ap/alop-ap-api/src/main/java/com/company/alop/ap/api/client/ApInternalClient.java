package com.company.alop.ap.api.client;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;

/**
 * Internal service-to-service client contract for AP.
 * Used by OwnerSettlement and other domains to create AP payables without bypassing AP.
 */
public interface ApInternalClient {

  record CreateSourcePayableRequest(
      long tenantId,
      String payableNo,
      long supplierId,
      String sourceType,
      long sourceId,
      String currency,
      BigDecimal originalAmount,
      LocalDate dueDate) {}

  record SourcePayableResult(long payableId, String payableNo, boolean created) {}

  record PayableSummaryDto(
      long payableId,
      long tenantId,
      long supplierId,
      String sourceType,
      long sourceId,
      String currency,
      BigDecimal outstandingAmount,
      String status) {}

  SourcePayableResult createSourcePayable(CreateSourcePayableRequest request);

  Optional<PayableSummaryDto> findPayableById(long tenantId, long payableId);

  Optional<BigDecimal> findOutstandingAmount(long tenantId, long payableId);
}
