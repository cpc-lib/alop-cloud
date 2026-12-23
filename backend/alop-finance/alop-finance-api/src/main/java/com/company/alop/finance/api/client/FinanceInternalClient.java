package com.company.alop.finance.api.client;

import com.company.alop.finance.api.dto.RefundReservationDto;
import java.math.BigDecimal;
import java.util.List;

/** Published internal mTLS client contract for payment/refund integration. */
public interface FinanceInternalClient {

  RefundReservationDto reserveRefund(
      long tenantId, String refundRequestId, long paymentOrderId, long originalPaymentTransactionId,
      long customerId, BigDecimal requestedAmount, String currency, List<Long> allocationIds);

  RefundReservationDto confirmRefund(long tenantId, String reservationNo, BigDecimal amount);

  RefundReservationDto releaseRefund(long tenantId, String reservationNo);
}
