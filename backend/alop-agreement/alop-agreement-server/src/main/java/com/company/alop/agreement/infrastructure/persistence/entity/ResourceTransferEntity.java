package com.company.alop.agreement.infrastructure.persistence.entity;

import java.math.BigDecimal;
import java.time.Instant;

/** MyBatis persistence entity for resource_transfer. */
public class ResourceTransferEntity {
  public long id;
  public long tenantId;
  public String transferNo;
  public long agreementId;
  public long customerId;
  public long fromResourceUnitId;
  public long toResourceUnitId;
  public Instant requestedEffectiveAt;
  public Instant actualEffectiveAt;
  public String reasonType;
  public String reason;
  public BigDecimal priceDifference;
  public BigDecimal depositDifference;
  public String billingImpactStatus;
  public String status;
  public String workflowInstanceId;
  public int version;
  public Long createdBy;
  public Instant createdAt;
  public Long updatedBy;
  public Instant updatedAt;
}
