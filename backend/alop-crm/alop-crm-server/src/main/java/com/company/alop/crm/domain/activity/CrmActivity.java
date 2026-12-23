package com.company.alop.crm.domain.activity;

import com.company.alop.crm.domain.model.CrmErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Objects;

/** Append-only customer/opportunity activity record. */
public class CrmActivity {

  public long id;
  public long tenantId;
  public long customerId;
  public Long opportunityId;
  public String activityType;
  public String content;
  public long operatorId;
  public Instant occurredAt;
  public Instant nextFollowAt;

  public static CrmActivity record(
      long id, long tenantId, long customerId, Long opportunityId, String activityType,
      String content, long operatorId, Instant nextFollowAt, Instant now) {
    if (id <= 0 || tenantId <= 0 || customerId <= 0 || operatorId <= 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    if (activityType == null || activityType.isBlank()) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    Objects.requireNonNull(now, "now must not be null");
    CrmActivity a = new CrmActivity();
    a.id = id;
    a.tenantId = tenantId;
    a.customerId = customerId;
    a.opportunityId = opportunityId;
    a.activityType = activityType.trim();
    a.content = content;
    a.operatorId = operatorId;
    a.occurredAt = now;
    a.nextFollowAt = nextFollowAt;
    return a;
  }

  public static CrmActivity rehydrate(
      long id, long tenantId, long customerId, Long opportunityId, String activityType,
      String content, long operatorId, Instant occurredAt, Instant nextFollowAt) {
    CrmActivity a = new CrmActivity();
    a.id = id;
    a.tenantId = tenantId;
    a.customerId = customerId;
    a.opportunityId = opportunityId;
    a.activityType = activityType;
    a.content = content;
    a.operatorId = operatorId;
    a.occurredAt = occurredAt;
    a.nextFollowAt = nextFollowAt;
    return a;
  }
}
