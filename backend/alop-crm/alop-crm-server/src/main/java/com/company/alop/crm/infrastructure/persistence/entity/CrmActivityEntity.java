package com.company.alop.crm.infrastructure.persistence.entity;

import java.time.Instant;

public class CrmActivityEntity {
  public long id;
  public long tenantId;
  public long customerId;
  public Long opportunityId;
  public String activityType;
  public String content;
  public long operatorId;
  public Instant occurredAt;
  public Instant nextFollowAt;
}
