package com.company.alop.agreement.infrastructure.persistence.entity;

import java.time.Instant;

/** MyBatis persistence entity for renewal_priority. */
public class RenewalPriorityEntity {
  public long id;
  public long tenantId;
  public long agreementId;
  public long customerId;
  public long resourceUnitId;
  public Instant priorityStart;
  public Instant priorityEnd;
  public String priorityMode;
  public String status;
  public Instant decisionAt;
  public Long decisionBy;
  public String decisionReason;
}
