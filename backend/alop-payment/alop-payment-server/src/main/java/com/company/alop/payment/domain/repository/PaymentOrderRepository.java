package com.company.alop.payment.domain.repository;

import com.company.alop.payment.domain.paymentorder.PaymentOrder;
import java.util.List;
import java.util.Optional;

public interface PaymentOrderRepository {

  Optional<PaymentOrder> findByTenantAndPaymentNo(long tenantId, String paymentNo);

  Optional<PaymentOrder> findByPaymentNoGlobally(String paymentNo);

  Optional<PaymentOrder> findById(long tenantId, long paymentOrderId);

  List<PaymentOrder> findUnknownOrders(int limit);

  boolean saveNew(PaymentOrder order, String channel, String idempotencyKey);

  boolean updateStatusWithVersion(PaymentOrder order, int expectedVersion);
}
