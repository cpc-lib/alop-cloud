package com.company.alop.agreement.infrastructure.persistence.entity;

import java.math.BigDecimal;

/** MyBatis persistence entity for handover_item. */
public class HandoverItemEntity {
  public long id;
  public long tenantId;
  public long handoverOrderId;
  public String itemType;
  public String itemName;
  public String beforeValue;
  public String afterValue;
  public BigDecimal amount;
  public Long evidenceFileId;
}
