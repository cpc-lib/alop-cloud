package com.company.alop.operations.infrastructure.persistence.entity;

import java.time.Instant;

public class RenovationOrderEntity {
  public long id;
  public long tenantId;
  public String renovationNo;
  public long resourceUnitId;
  public Instant startTime;
  public Instant endTime;
  public String status;
  public String reason;
  public int version;
}
