package com.company.alop.invoice.infrastructure.client;

import java.math.BigDecimal;

/** Anticorruption client port querying reserved invoice quota from Finance Service. */
public interface FinanceQuotaClient {
  BigDecimal queryReservedQuota(long tenantId, long customerId);
}
