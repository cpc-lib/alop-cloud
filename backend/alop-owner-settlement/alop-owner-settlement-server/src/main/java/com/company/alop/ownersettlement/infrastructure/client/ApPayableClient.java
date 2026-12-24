package com.company.alop.ownersettlement.infrastructure.client;

import com.company.alop.ownersettlement.api.enums.OwnerPayableStatus;
import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Port for requesting OwnerPayable creation inside the AP bounded context (INV-OS-3, INV-OS-7).
 * OwnerSettlement never initiates direct payouts.
 */
public interface ApPayableClient {

  record CreateOwnerPayableRequest(
      long tenantId,
      String sourceType,
      String sourceId,
      long ownerId,
      LocalDate periodStart,
      LocalDate periodEnd,
      BigDecimal payableAmount,
      String currency,
      String idempotencyKey) {}

  record CreateOwnerPayableResponse(long apPayableId, OwnerPayableStatus status) {}

  CreateOwnerPayableResponse createOwnerPayable(CreateOwnerPayableRequest request);
}
