package com.company.alop.operations.infrastructure.persistence.entity;

import java.time.Instant;

public class ConflictTaskEntity {
  public long id;
  public long tenantId;
  public String taskNo;
  public long resourceUnitId;
  public String sourceType;
  public long sourceId;
  public Instant conflictStart;
  public Instant conflictEnd;
  public String status;
  public String resolution;
  public int version;
}
