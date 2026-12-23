package com.company.alop.operations.infrastructure.persistence.entity;

import java.math.BigDecimal;

public class HandoverOperationEntity {
  public long id;
  public long tenantId;
  public String handoverNo;
  public long agreementId;
  public long resourceUnitId;
  public String handoverType;
  public String status;
  public BigDecimal waterReading;
  public BigDecimal electricityReading;
  public boolean utilitySettled;
  public boolean fixedUtilityMode;
  public String parkingSpaceNo;
  public String vehiclePlateNo;
  public String accessDeviceStatus;
  public int version;
}
