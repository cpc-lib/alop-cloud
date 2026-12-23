package com.company.alop.crm.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;

public class QuotationItemEntity {
  public long id;
  public long tenantId;
  public long quotationVersionId;
  public long resourceUnitId;
  public long offeringId;
  public Instant startTime;
  public Instant endTime;
  public BigDecimal quantity;
  public BigDecimal unitPrice;
  public BigDecimal guidancePrice;
  public BigDecimal floorPrice;
  public BigDecimal discountAmount;
  public BigDecimal finalAmount;
}
