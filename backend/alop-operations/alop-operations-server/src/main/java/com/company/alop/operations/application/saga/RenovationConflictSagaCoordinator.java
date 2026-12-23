package com.company.alop.operations.application.saga;

import com.company.alop.framework.common.error.BusinessException;
import com.company.alop.operations.api.enums.RenovationStatus;
import com.company.alop.operations.application.command.OperationsEventPublisher;
import com.company.alop.operations.domain.conflicttask.ConflictTask;
import com.company.alop.operations.domain.event.RenovationCompletedEvent;
import com.company.alop.operations.domain.event.RenovationStartedEvent;
import com.company.alop.operations.domain.model.OperationsErrors;
import com.company.alop.operations.domain.renovation.RenovationOrder;
import com.company.alop.operations.domain.repository.ConflictTaskRepository;
import com.company.alop.operations.domain.repository.RenovationRepository;
import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

/**
 * Coordinates renovation schedule blocking with conflict task creation.
 * UNKNOWN outcomes remain unresolved and are never treated as released.
 */
public class RenovationConflictSagaCoordinator {

  private final RenovationRepository renovations;
  private final ConflictTaskRepository conflictTasks;
  private final ScheduleBlockPort scheduleBlockPort;
  private final OperationsEventPublisher publisher;

  public RenovationConflictSagaCoordinator(
      RenovationRepository renovations,
      ConflictTaskRepository conflictTasks,
      ScheduleBlockPort scheduleBlockPort) {
    this(renovations, conflictTasks, scheduleBlockPort, OperationsEventPublisher.noop());
  }

  public RenovationConflictSagaCoordinator(
      RenovationRepository renovations,
      ConflictTaskRepository conflictTasks,
      ScheduleBlockPort scheduleBlockPort,
      OperationsEventPublisher publisher) {
    this.renovations = Objects.requireNonNull(renovations, "renovations must not be null");
    this.conflictTasks = Objects.requireNonNull(conflictTasks, "conflictTasks must not be null");
    this.scheduleBlockPort = Objects.requireNonNull(scheduleBlockPort, "scheduleBlockPort must not be null");
    this.publisher = Objects.requireNonNull(publisher, "publisher must not be null");
  }

  public Optional<ConflictTask> startWithScheduleBlock(
      long tenantId, long renovationOrderId, long conflictTaskId, String taskNo) {
    RenovationOrder order = renovations.findRenovation(tenantId, renovationOrderId)
        .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
    if (order.status != RenovationStatus.APPROVED) {
      throw new BusinessException(OperationsErrors.INVALID_STATE_TRANSITION);
    }
    ScheduleBlockPort.Outcome outcome = scheduleBlockPort.block(
        tenantId, order.resourceUnitId, order.id, "RENOVATION");
    if (outcome == ScheduleBlockPort.Outcome.CONFLICT) {
      ConflictTask task = ConflictTask.create(
          conflictTaskId, tenantId, taskNo, order.resourceUnitId, "RENOVATION", order.id,
          order.startTime, order.endTime);
      conflictTasks.save(task);
      return Optional.of(task);
    }
    if (outcome == ScheduleBlockPort.Outcome.UNKNOWN) {
      return Optional.empty();
    }
    order.start();
    renovations.save(order);
    Instant now = Clock.systemUTC().instant();
    publisher.publish(List.of(new RenovationStartedEvent(order.id, order.tenantId,
        order.renovationNo, order.resourceUnitId, order.startTime, order.endTime, now)));
    return Optional.empty();
  }

  public void completeAndRelease(long tenantId, long renovationOrderId) {
    RenovationOrder order = renovations.findRenovation(tenantId, renovationOrderId)
        .orElseThrow(() -> new BusinessException(OperationsErrors.NOT_FOUND));
    order.complete();
    renovations.save(order);
    scheduleBlockPort.release(tenantId, order.resourceUnitId, order.id);
    Instant now = Clock.systemUTC().instant();
    publisher.publish(List.of(new RenovationCompletedEvent(order.id, order.tenantId,
        order.renovationNo, order.resourceUnitId, now)));
  }
}
