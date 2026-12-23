package com.company.alop.crm.domain.viewing;

import com.company.alop.crm.api.enums.ViewingStatus;
import com.company.alop.crm.domain.model.CrmErrors;
import com.company.alop.framework.common.error.BusinessException;
import java.time.Instant;
import java.util.Objects;

/** Viewing appointment aggregate root. */
public class Viewing {

  public long id;
  public long tenantId;
  public String viewingNo;
  public long customerId;
  public Long opportunityId;
  public Instant appointmentTime;
  public long advisorId;
  public ViewingStatus status;
  public Instant arrivedAt;
  public Instant completedAt;
  public String customerFeedback;
  public String intentionLevel;
  public String advisorComment;
  public Instant nextFollowAt;

  public static Viewing create(
      long id, long tenantId, String viewingNo, long customerId, Long opportunityId,
      Instant appointmentTime, long advisorId) {
    if (id <= 0 || tenantId <= 0 || customerId <= 0 || advisorId <= 0) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    if (viewingNo == null || viewingNo.isBlank()) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    Objects.requireNonNull(appointmentTime, "appointmentTime must not be null");
    Viewing v = new Viewing();
    v.id = id;
    v.tenantId = tenantId;
    v.viewingNo = viewingNo.trim();
    v.customerId = customerId;
    v.opportunityId = opportunityId;
    v.appointmentTime = appointmentTime;
    v.advisorId = advisorId;
    v.status = ViewingStatus.PENDING;
    return v;
  }

  public static Viewing rehydrate(
      long id, long tenantId, String viewingNo, long customerId, Long opportunityId,
      Instant appointmentTime, long advisorId, ViewingStatus status, Instant arrivedAt,
      Instant completedAt, String customerFeedback, String intentionLevel,
      String advisorComment, Instant nextFollowAt) {
    Viewing v = new Viewing();
    v.id = id;
    v.tenantId = tenantId;
    v.viewingNo = viewingNo;
    v.customerId = customerId;
    v.opportunityId = opportunityId;
    v.appointmentTime = appointmentTime;
    v.advisorId = advisorId;
    v.status = status;
    v.arrivedAt = arrivedAt;
    v.completedAt = completedAt;
    v.customerFeedback = customerFeedback;
    v.intentionLevel = intentionLevel;
    v.advisorComment = advisorComment;
    v.nextFollowAt = nextFollowAt;
    return v;
  }

  public void confirm() {
    if (status != ViewingStatus.PENDING) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    status = ViewingStatus.CONFIRMED;
  }

  public void arrive(Instant now) {
    if (status != ViewingStatus.CONFIRMED) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    this.arrivedAt = Objects.requireNonNull(now, "now must not be null");
    status = ViewingStatus.ARRIVED;
  }

  public void complete(
      String feedback, String intentionLevel, String advisorComment, Instant nextFollowAt,
      Instant now) {
    if (status != ViewingStatus.ARRIVED) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    if (intentionLevel == null || intentionLevel.isBlank()) {
      throw new BusinessException(CrmErrors.INVALID_ARGUMENT);
    }
    this.customerFeedback = feedback;
    this.intentionLevel = intentionLevel.trim();
    this.advisorComment = advisorComment;
    this.nextFollowAt = nextFollowAt;
    this.completedAt = Objects.requireNonNull(now, "now must not be null");
    status = ViewingStatus.COMPLETED;
  }

  public void cancel() {
    if (status != ViewingStatus.PENDING && status != ViewingStatus.CONFIRMED) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    status = ViewingStatus.CANCELLED;
  }

  public void markNoShow() {
    if (status != ViewingStatus.CONFIRMED) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    status = ViewingStatus.NO_SHOW;
  }

  public void reschedule(Instant newTime) {
    if (status != ViewingStatus.PENDING && status != ViewingStatus.CONFIRMED) {
      throw new BusinessException(CrmErrors.INVALID_STATE_TRANSITION);
    }
    this.appointmentTime = Objects.requireNonNull(newTime, "newTime must not be null");
    this.status = ViewingStatus.PENDING;
  }
}
