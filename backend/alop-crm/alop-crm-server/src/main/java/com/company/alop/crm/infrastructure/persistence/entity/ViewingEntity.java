package com.company.alop.crm.infrastructure.persistence.entity;

import java.time.Instant;

public class ViewingEntity {
  public long id;
  public long tenantId;
  public String viewingNo;
  public long customerId;
  public Long opportunityId;
  public Instant appointmentTime;
  public long advisorId;
  public String status;
  public Instant arrivedAt;
  public Instant completedAt;
  public String customerFeedback;
  public String intentionLevel;
  public String advisorComment;
  public Instant nextFollowAt;
}
