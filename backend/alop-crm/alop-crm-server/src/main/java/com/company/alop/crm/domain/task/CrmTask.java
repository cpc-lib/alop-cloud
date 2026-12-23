package com.company.alop.crm.domain.task;

import com.company.alop.crm.domain.model.CrmErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;

/** Follow-up task aggregate for CRM users. */
public class CrmTask {

  public long id;
  public long tenantId;
  public String taskNo;
  public Long customerId;
  public Long opportunityId;
  public String taskType;
  public String title;
  public Instant dueAt;
  public long ownerUserId;
  public String status;

  public static CrmTask create(
      long id, long tenantId, String taskNo, Long customerId, Long opportunityId,
      String taskType, String title, Instant dueAt, long ownerUserId) {
    if (id <= 0 || tenantId <= 0 || ownerUserId <= 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    if (taskNo == null || taskNo.isBlank() || taskType == null || taskType.isBlank()
        || title == null || title.isBlank()) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    CrmTask t = new CrmTask();
    t.id = id;
    t.tenantId = tenantId;
    t.taskNo = taskNo.trim();
    t.customerId = customerId;
    t.opportunityId = opportunityId;
    t.taskType = taskType.trim();
    t.title = title.trim();
    t.dueAt = dueAt;
    t.ownerUserId = ownerUserId;
    t.status = "OPEN";
    return t;
  }

  public void complete() {
    if (!"OPEN".equals(status)) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    status = "DONE";
  }

  public void cancel() {
    if (!"OPEN".equals(status)) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    status = "CANCELLED";
  }
}
