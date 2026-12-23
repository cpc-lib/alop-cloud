package com.company.alop.ap.domain.repository;

import com.company.alop.ap.domain.payout.PayoutOrder;
import java.util.Optional;

/** Domain port for payout intent/fact persistence keyed by request/provider request number. */
public interface PayoutOrderRepository {
  Optional<PayoutOrder> findByRequestId(long tenantId, long requestId);

  Optional<PayoutOrder> findByProviderRequestNo(long tenantId, String providerRequestNo);

  boolean save(PayoutOrder payoutOrder, int expectedVersion);
}
