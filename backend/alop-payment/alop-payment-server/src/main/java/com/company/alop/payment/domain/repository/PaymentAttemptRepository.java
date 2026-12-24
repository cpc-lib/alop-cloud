package com.company.alop.payment.domain.repository;

import com.company.alop.payment.domain.paymentattempt.PaymentAttempt;
import java.util.List;
import java.util.Optional;

public interface PaymentAttemptRepository {

  Optional<PaymentAttempt> findLatestByOrder(long tenantId, long paymentOrderId);

  Optional<PaymentAttempt> findActiveByOrder(long tenantId, long paymentOrderId);

  List<PaymentAttempt> findUnknownAttempts(int limit);

  boolean saveNew(PaymentAttempt attempt, long paymentOrderId, String attemptNo);
}
