package com.company.alop.payment.application.saga;

import com.company.alop.payment.domain.model.Money;

/**
 * Outbound port to Finance Context for idempotent refund amount reservation (DOMAIN-SPEC section 19).
 */
public interface FinanceRefundReservationPort {

  String reserveRefundAmount(long tenantId, long paymentOrderId, Money refundAmount, String refundRequestId);

  void confirmRefundReservation(long tenantId, String reservationId, String refundNo);

  void releaseRefundReservation(long tenantId, String reservationId, String reason);
}
