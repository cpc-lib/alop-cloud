package com.company.alop.crm.infrastructure.persistence.entity;

import java.time.Instant;

public class OwnershipHistoryEntity {
  public long id;
  public long tenantId;
  public long customerId;
  public Long oldOwnerId;
  public Long newOwnerId;
  public String reason;
  public long changedBy;
  public Instant changedAt;
}
