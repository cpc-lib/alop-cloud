package com.company.alop.operations.infrastructure.persistence.entity;

import java.time.Instant;

public class WorkOrderLogEntity {
  public long id;
  public long tenantId;
  public long workOrderId;
  public String action;
  public String fromStatus;
  public String toStatus;
  public Long operatorId;
  public String remark;
  public Instant occurredAt;
}
