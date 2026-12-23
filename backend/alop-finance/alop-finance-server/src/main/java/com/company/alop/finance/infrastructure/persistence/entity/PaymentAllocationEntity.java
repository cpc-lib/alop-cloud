package com.company.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;

public class PaymentAllocationEntity {
  public long id;
  public long tenantId;
  public long collectionId;
  public long receivableId;
  public BigDecimal allocationAmount;
  public String allocationType;
  public Long operatorId;
  public Instant allocatedAt;
  public String status;
}
