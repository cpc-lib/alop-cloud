package com.company.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;

public class SecurityDepositAccountEntity {
  public long id;
  public long tenantId;
  public long agreementId;
  public long customerId;
  public String currency;
  public BigDecimal requiredAmount;
  public BigDecimal receivedAmount;
  public BigDecimal deductedAmount;
  public BigDecimal refundedAmount;
  public BigDecimal reservedRefundAmount;
  public BigDecimal availableBalance;
  public String status;
  public int version;
}
