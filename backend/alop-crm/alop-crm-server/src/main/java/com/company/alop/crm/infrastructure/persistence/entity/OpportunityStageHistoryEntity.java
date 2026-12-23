package com.company.alop.crm.infrastructure.persistence.entity;

import java.time.Instant;

public class OpportunityStageHistoryEntity {
  public long id;
  public long tenantId;
  public long opportunityId;
  public String fromStage;
  public String toStage;
  public long changedBy;
  public Instant changedAt;
  public Long durationSeconds;
  public String reason;
}
