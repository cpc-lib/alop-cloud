package com.company.alop.crm.infrastructure.persistence.entity;

import java.time.Instant;

public class CustomerMergeRecordEntity {
  public long id;
  public long tenantId;
  public long sourceCustomerId;
  public long targetCustomerId;
  public String mergeSnapshot;
  public long mergedBy;
  public Instant mergedAt;
}
