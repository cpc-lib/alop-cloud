package com.company.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;

public class ReceivableEntity {
  public long id;
  public long tenantId;
  public String receivableNo;
  public long customerId;
  public long agreementId;
  public long billId;
  public String chargeType;
  public LocalDate dueDate;
  public BigDecimal originalAmount;
  public BigDecimal adjustmentAmount;
  public BigDecimal receivableAmount;
  public BigDecimal allocatedAmount;
  public BigDecimal outstandingAmount;
  public String status;
  public int version;
  public Instant createdAt;
  public Instant updatedAt;
}
