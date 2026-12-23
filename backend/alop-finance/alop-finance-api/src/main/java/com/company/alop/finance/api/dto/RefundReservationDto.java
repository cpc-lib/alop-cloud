package com.company.alop.finance.api.dto;

import com.company.alop.finance.api.enums.RefundReservationStatus;
import java.math.BigDecimal;
import java.util.List;

public record RefundReservationDto(
    long id,
    long tenantId,
    String reservationNo,
    String refundRequestId,
    long paymentOrderId,
    long originalPaymentTransactionId,
    long customerId,
    String currency,
    BigDecimal requestedAmount,
    BigDecimal reservedAmount,
    BigDecimal confirmedAmount,
    RefundReservationStatus status,
    int version,
    List<Target> targets) {

  public record Target(String targetType, long targetId, BigDecimal reservedAmount) {}
}
