package com.company.alop.operations.infrastructure.persistence.entity;

import java.time.Instant;

public class WorkOrderEntity {
  public long id;
  public long tenantId;
  public String workOrderNo;
  public String workOrderType;
  public Long resourceUnitId;
  public Long customerId;
  public Long agreementId;
  public String externalTicketId;
  public String priority;
  public String status;
  public Long assigneeId;
  public Instant slaDueAt;
  public String description;
  public int version;
  public Instant createdAt;
  public Instant updatedAt;
}
