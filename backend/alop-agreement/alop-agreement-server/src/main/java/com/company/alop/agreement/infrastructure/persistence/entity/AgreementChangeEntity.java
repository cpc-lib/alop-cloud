package com.company.alop.agreement.infrastructure.persistence.entity;

import java.time.Instant;

/** MyBatis persistence entity for agreement_change. */
public class AgreementChangeEntity {
  public long id;
  public long tenantId;
  public long agreementId;
  public String changeNo;
  public String changeType;
  public Instant effectiveDate;
  public String reason;
  public String beforeSnapshot;
  public String afterSnapshot;
  public String workflowInstanceId;
  public String status;
  public Instant createdAt;
}
