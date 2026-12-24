package com.company.alop.payment.domain.repository;

import com.company.alop.payment.domain.refund.RefundOrder;
import com.company.alop.payment.domain.refund.RefundTransaction;
import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;

public interface RefundOrderRepository {

  Optional<RefundOrder> findByTenantAndRefundNo(long tenantId, String refundNo);

  Optional<RefundOrder> findByRefundNoGlobally(String refundNo);

  BigDecimal sumActiveRefundAmount(long tenantId, long paymentOrderId);

  List<RefundOrder> findUnknownRefunds(int limit);

  boolean saveNew(RefundOrder refundOrder, String refundNo, long originalTransactionId);

  boolean markSucceeded(RefundOrder refundOrder, String providerRefundNo, int expectedVersion);

  boolean markUnknownFailed(long tenantId, long refundId, int expectedVersion);

  boolean saveRefundTransaction(RefundTransaction transaction);
}
