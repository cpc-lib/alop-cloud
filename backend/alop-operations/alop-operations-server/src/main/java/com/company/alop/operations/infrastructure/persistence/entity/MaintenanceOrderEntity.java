package com.company.alop.operations.infrastructure.persistence.entity;

import java.time.Instant;

public class MaintenanceOrderEntity {
  public long id;
  public long tenantId;
  public String maintenanceNo;
  public long resourceUnitId;
  public boolean emergency;
  public Instant plannedStart;
  public Instant plannedEnd;
  public String status;
  public String problem;
  public int version;
}
