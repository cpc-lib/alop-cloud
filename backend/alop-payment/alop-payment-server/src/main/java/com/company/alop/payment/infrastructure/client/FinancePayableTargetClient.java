package com.company.alop.payment.infrastructure.client;

import com.company.alop.payment.api.enums.BusinessType;
import com.company.alop.payment.domain.model.Money;
import java.util.List;

/**
 * Outbound client contract for Finance internal {@code GetPayableTargets} API.
 * Server-authoritative payable amounts must always be fetched from Finance (DOMAIN-SPEC section 5).
 */
public interface FinancePayableTargetClient {

  record PayableTarget(
      BusinessType businessType,
      long businessId,
      String businessNoSnapshot,
      String chargeTypeSnapshot,
      Money payableAmount) {}

  List<PayableTarget> getPayableTargets(long tenantId, long customerId, List<Long> businessIds);
}
