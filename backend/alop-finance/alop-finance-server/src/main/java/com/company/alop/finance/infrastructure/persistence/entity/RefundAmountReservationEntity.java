package com.company.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;

public class RefundAmountReservationEntity {
  public long id;
  public long tenantId;
  public String reservationNo;
  public String refundRequestId;
  public long paymentOrderId;
  public long originalPaymentTransactionId;
  public long customerId;
  public String currency;
  public BigDecimal requestedAmount;
  public BigDecimal reservedAmount;
  public BigDecimal confirmedAmount;
  public String status;
  public Instant expireAt;
  public int version;
}
