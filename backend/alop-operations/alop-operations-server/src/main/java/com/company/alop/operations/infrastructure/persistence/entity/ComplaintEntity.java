package com.company.alop.operations.infrastructure.persistence.entity;

import java.time.Instant;

public class ComplaintEntity {
  public long id;
  public long tenantId;
  public String complaintNo;
  public long customerId;
  public Long workOrderId;
  public String category;
  public String description;
  public String status;
  public String resolution;
  public int version;
  public Instant createdAt;
}
