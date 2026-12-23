package com.company.alop.ap.domain.repository;

import com.company.alop.ap.domain.paymentrequest.PaymentRequest;
import java.util.Optional;

/** Domain port for PaymentRequest persistence and active-overlap checks. */
public interface PaymentRequestRepository {
  Optional<PaymentRequest> findById(long tenantId, long requestId);

  boolean hasActiveRequestForPayable(long tenantId, long payableId);

  boolean save(PaymentRequest request, int expectedVersion);
}
