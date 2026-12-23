package com.company.alop.agreement.infrastructure.persistence.entity;

import java.time.Instant;

/** MyBatis persistence entity for handover_order. */
public class HandoverOrderEntity {
  public long id;
  public long tenantId;
  public String handoverNo;
  public long agreementId;
  public String handoverType;
  public Instant plannedAt;
  public Instant completedAt;
  public String status;
  public Long signedFileId;
}
