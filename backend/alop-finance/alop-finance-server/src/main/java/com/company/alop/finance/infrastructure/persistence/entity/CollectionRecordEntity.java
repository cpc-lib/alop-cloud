package com.company.alop.finance.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;

public class CollectionRecordEntity {
  public long id;
  public long tenantId;
  public String collectionNo;
  public long customerId;
  public String collectionType;
  public String sourceType;
  public long sourceId;
  public String currency;
  public BigDecimal amount;
  public BigDecimal allocatedAmount;
  public BigDecimal unallocatedAmount;
  public Instant collectionDate;
  public String status;
  public int version;
}
