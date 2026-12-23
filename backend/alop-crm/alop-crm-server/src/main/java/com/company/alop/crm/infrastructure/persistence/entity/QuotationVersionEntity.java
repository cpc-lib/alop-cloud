package com.company.alop.crm.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;

public class QuotationVersionEntity {
  public long id;
  public long tenantId;
  public long quotationId;
  public int versionNo;
  public String currency;
  public Instant validFrom;
  public Instant validUntil;
  public BigDecimal subtotalAmount;
  public BigDecimal discountAmount;
  public BigDecimal totalAmount;
  public BigDecimal depositAmount;
  public Integer billingCycleMonths;
  public String status;
  public String approvalInstanceId;
  public long createdBy;
  public Instant createdAt;
}
