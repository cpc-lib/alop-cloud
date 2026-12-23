package com.company.alop.operations.domain.renovation;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.api.enums.RenovationStatus;
import com.company.alop.operations.domain.model.OperationsErrors;
import com.company.alop.operations.domain.model.TimeWindow;
import java.time.Instant;
import java.util.Objects;

/** RenovationOrder aggregate root following the frozen state machine. */
public class RenovationOrder {

  public long id;
  public long tenantId;
  public String renovationNo;
  public long resourceUnitId;
  public Instant startTime;
  public Instant endTime;
  public RenovationStatus status;
  public String reason;
  public int version;

  public static RenovationOrder create(
      long id, long tenantId, String renovationNo, long resourceUnitId,
      Instant startTime, Instant endTime, String reason) {
    if (id <= 0 || tenantId <= 0 || resourceUnitId <= 0) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    if (renovationNo == null || renovationNo.isBlank()) {
      throw new BusinessException(OperationsErrors.INVALID_ARGUMENT);
    }
    new TimeWindow(startTime, endTime);
    RenovationOrder order = new RenovationOrder();
    order.id = id;
    order.tenantId = tenantId;
    order.renovationNo = renovationNo.trim();
    order.resourceUnitId = resourceUnitId;
    order.startTime = startTime;
    order.endTime = endTime;
    order.status = RenovationStatus.DRAFT;
    order.reason = reason;
    order.version = 0;
    return order;
  }

  public static RenovationOrder rehydrate(
      long id, long tenantId, String renovationNo, long resourceUnitId,
      Instant startTime, Instant endTime, RenovationStatus status, String reason, int version) {
    RenovationOrder order = new RenovationOrder();
    order.id = id;
    order.tenantId = tenantId;
    order.renovationNo = renovationNo;
    order.resourceUnitId = resourceUnitId;
    order.startTime = startTime;
    order.endTime = endTime;
    order.status = status;
    order.reason = reason;
    order.version = version;
    return order;
  }

  public void submit() {
    transition(RenovationStatus.PENDING_APPROVAL);
  }

  public void approve() {
    transition(RenovationStatus.APPROVED);
  }

  public void reject() {
    transition(RenovationStatus.DRAFT);
  }

  public void start() {
    transition(RenovationStatus.IN_PROGRESS);
  }

  public void complete() {
    transition(RenovationStatus.COMPLETED);
  }

  public void cancel() {
    transition(RenovationStatus.CANCELLED);
  }

  public void cancelBeforeStart() {
    transition(RenovationStatus.CANCELLED);
  }

  public TimeWindow window() {
    return new TimeWindow(startTime, endTime);
  }

  private void transition(RenovationStatus target) {
    if (!canTransition(status, target)) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    this.status = target;
    this.version++;
  }

  private static boolean canTransition(RenovationStatus current, RenovationStatus target) {
    return switch (current) {
      case DRAFT -> target == RenovationStatus.PENDING_APPROVAL || target == RenovationStatus.CANCELLED;
      case PENDING_APPROVAL -> target == RenovationStatus.APPROVED || target == RenovationStatus.DRAFT;
      case APPROVED -> target == RenovationStatus.IN_PROGRESS || target == RenovationStatus.CANCELLED;
      case IN_PROGRESS -> target == RenovationStatus.COMPLETED;
      case COMPLETED, CANCELLED -> false;
    };
  }

  public boolean isActive() {
    return status == RenovationStatus.APPROVED || status == RenovationStatus.IN_PROGRESS;
  }

  public boolean conflictsWith(Instant otherStart, Instant otherEnd) {
    Objects.requireNonNull(otherStart, "otherStart must not be null");
    Objects.requireNonNull(otherEnd, "otherEnd must not be null");
    return window().overlaps(new TimeWindow(otherStart, otherEnd));
  }
}
