package com.company.alop.crm.infrastructure.persistence.entity;

import java.time.Instant;

public class CrmTaskEntity {
  public long id;
  public long tenantId;
  public String taskNo;
  public Long customerId;
  public Long opportunityId;
  public String taskType;
  public String title;
  public Instant dueAt;
  public long ownerUserId;
  public String status;
}
